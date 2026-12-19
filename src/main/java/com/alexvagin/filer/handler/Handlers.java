package com.alexvagin.filer.handler;

import com.alexvagin.filer.error.AttributePreservationError;
import com.alexvagin.filer.error.FileError;
import com.alexvagin.filer.error.InvalidTargetNameError;
import com.alexvagin.filer.error.PathTooLongError;
import com.alexvagin.filer.error.SourceDeleteAfterMoveError;
import com.alexvagin.filer.error.SourceReadOnlyError;
import com.alexvagin.filer.error.TargetAlreadyExistsError;
import com.alexvagin.filer.error.TargetDirectoryMissingError;
import com.alexvagin.filer.error.TargetReadOnlyError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * EN: Collection of prebuilt, composable {@link ErrorHandler} implementations for all common error classes.
 * Handlers that only apply conditionally (such as {@link #deleteSourceIfDuplicate()}, {@link #overwriteIfNewer()},
 * or {@link #retry(int, Duration)}) return {@link Resolution#pass()} when their condition is not met,
 * enabling clean chaining via {@link ErrorHandler#orElse(ErrorHandler)}.
 * <p>
 * RU: Набор готовых (prebuilt) и комбинируемых обработчиков {@link ErrorHandler} для типовых классов ошибок.
 * Условные обработчики ({@link #deleteSourceIfDuplicate()}, {@link #overwriteIfNewer()}, {@link #retry(int, Duration)})
 * возвращают {@link Resolution#pass()}, если условие не выполнено, что позволяет удобно связывать их через
 * {@link ErrorHandler#orElse(ErrorHandler)}.
 */
public final class Handlers {

    private static final Logger LOG = LoggerFactory.getLogger(Handlers.class);
    private static final Pattern ILLEGAL_FILENAME_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\x00-\\x1F]");
    private static final Set<String> WINDOWS_RESERVED_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    );
    private static final DateTimeFormatter TIMESTAMP_FMT =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS").withZone(ZoneOffset.UTC);

    private Handlers() {
    }

    // ==================== Universal / Универсальные ====================

    /** EN: Fails the operation immediately with the error's underlying cause. / RU: Немедленно завершает операцию с ошибкой. */
    public static ErrorHandler<FileError> failFast() {
        return (error, ctx) -> Resolution.fail(error.cause());
    }

    /** EN: Logs the error at ERROR level and fails the operation. / RU: Логирует ошибку на уровне ERROR и завершает операцию с ошибкой. */
    public static ErrorHandler<FileError> logAndFail() {
        return (error, ctx) -> {
            LOG.error("[{}] {} (source={}, target={}, attempt={})",
                    error.getClass().getSimpleName(), error.message(), error.source(), error.target(), ctx.attempt(),
                    error.cause());
            return Resolution.fail(error.cause());
        };
    }

    /** EN: Silently skips the file. / RU: Пропускает файл без логирования. */
    public static ErrorHandler<FileError> skip() {
        return (error, ctx) -> Resolution.skip();
    }

    /** EN: Logs the error at WARN level and skips the file. / RU: Логирует предупреждение и пропускает файл. */
    public static ErrorHandler<FileError> logAndSkip() {
        return (error, ctx) -> {
            LOG.warn("[{}] {} — skipping file (source={}, target={})",
                    error.getClass().getSimpleName(), error.message(), error.source(), error.target());
            return Resolution.skip();
        };
    }

    /** EN: Proceeds past a non-fatal check/warning (e.g. empty file, unknown extension). / RU: Игнорирует нефатальную проверку и продолжает обработку. */
    public static ErrorHandler<FileError> allowProceed() {
        return (error, ctx) -> Resolution.proceed();
    }

    /** EN: Deletes the source file and finishes with {@code DELETED}. / RU: Удаляет исходный файл и завершает со статусом {@code DELETED}. */
    public static ErrorHandler<FileError> deleteSource() {
        return (error, ctx) -> Resolution.deleteSource();
    }

    /**
     * EN: Retries up to {@code maxAttempts} times with a fixed delay; passes to fallback once exhausted.
     * RU: Повторяет шаг до {@code maxAttempts} раз с фиксированной паузой; по исчерпании передаёт управление дальше.
     */
    public static ErrorHandler<FileError> retry(int maxAttempts, Duration delay) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        Objects.requireNonNull(delay, "delay must not be null");
        return (error, ctx) -> {
            if (ctx.attempt() < maxAttempts && ctx.hasRetriesRemaining()) {
                return Resolution.retryAfter(delay);
            }
            return Resolution.pass();
        };
    }

    /**
     * EN: Alias for {@link #retry(int, Duration)} suitable for {@code InsufficientDiskSpaceError} or lock waits.
     * RU: Псевдоним {@link #retry(int, Duration)} для ожидания освобождения места на диске или снятия блокировки.
     */
    public static ErrorHandler<FileError> waitAndRetry(int maxAttempts, Duration waitTime) {
        return retry(maxAttempts, waitTime);
    }

    /**
     * EN: Retries with exponential backoff ({@code initialDelay * multiplier^(attempt - 1)}); passes once exhausted.
     * RU: Повторяет с экспоненциальной паузой ({@code initialDelay * multiplier^(attempt - 1)}); затем передаёт управление дальше.
     */
    public static ErrorHandler<FileError> retryWithExponentialBackoff(
            int maxAttempts, Duration initialDelay, double multiplier) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        Objects.requireNonNull(initialDelay, "initialDelay must not be null");
        if (multiplier < 1.0) {
            throw new IllegalArgumentException("multiplier must be >= 1.0");
        }
        return (error, ctx) -> {
            if (ctx.attempt() < maxAttempts && ctx.hasRetriesRemaining()) {
                long millis = Math.round(initialDelay.toMillis() * Math.pow(multiplier, ctx.attempt() - 1));
                return Resolution.retryAfter(Duration.ofMillis(Math.max(0L, millis)));
            }
            return Resolution.pass();
        };
    }

    // ==================== Source / Исходный файл ====================

    /**
     * EN: Clears the read-only attribute on {@code source} (Windows DOS and POSIX owner-write) and retries the step.
     * RU: Снимает атрибут read-only с {@code source} (Windows DOS и POSIX owner-write) и повторяет шаг.
     */
    public static ErrorHandler<FileError> clearReadOnlyAndRetry() {
        return (error, ctx) -> {
            Path source = error.source();
            if (source == null || !ctx.hasRetriesRemaining()) {
                return Resolution.pass();
            }
            clearReadOnlyAttribute(source);
            return Resolution.retry();
        };
    }

    /**
     * EN: Switches a {@code MOVE} operation into {@code COPY} when the source is read-only.
     * RU: Переключает операцию {@code MOVE} в режим {@code COPY}, если исходный файл read-only.
     */
    public static ErrorHandler<SourceReadOnlyError> copyInsteadOfMove() {
        return (error, ctx) -> Resolution.degradeToCopy();
    }

    /**
     * EN: Moves the source file into {@code quarantineDir} (preserving filename) and finishes as {@code QUARANTINED}.
     * RU: Переносит исходный файл в каталог карантина {@code quarantineDir} и завершает со статусом {@code QUARANTINED}.
     */
    public static ErrorHandler<FileError> moveToQuarantine(Path quarantineDir) {
        Objects.requireNonNull(quarantineDir, "quarantineDir must not be null");
        return (error, ctx) -> {
            Path src = error.source();
            if (src == null || src.getFileName() == null) {
                return Resolution.pass();
            }
            return Resolution.quarantine(quarantineDir.resolve(src.getFileName()));
        };
    }

    // ==================== Target / Целевой файл и каталог ====================

    /**
     * EN: Creates missing target parent directories via {@link Files#createDirectories} and retries Stage 4.
     * RU: Создаёт отсутствующие родительские каталоги через {@link Files#createDirectories} и повторяет этап 4.
     */
    public static ErrorHandler<TargetDirectoryMissingError> createDirectoriesAndRetry() {
        return (error, ctx) -> {
            if (!ctx.hasRetriesRemaining()) {
                return Resolution.pass();
            }
            Files.createDirectories(error.missingDirectory());
            return Resolution.retry();
        };
    }

    /** EN: Always overwrites an existing target file. / RU: Всегда перезаписывает существующий целевой файл. */
    public static ErrorHandler<TargetAlreadyExistsError> overwrite() {
        return (error, ctx) -> Resolution.overwrite();
    }

    /**
     * EN: Overwrites the existing target only if {@code source} has a newer {@code lastModifiedTime}; otherwise passes.
     * RU: Перезаписывает цель только если {@code source} новее по {@code lastModifiedTime}; иначе передаёт дальше.
     */
    public static ErrorHandler<TargetAlreadyExistsError> overwriteIfNewer() {
        return (error, ctx) -> {
            Instant srcTime = error.sourceLastModified();
            Instant dstTime = error.targetLastModified();
            if (srcTime != null && dstTime != null && srcTime.isAfter(dstTime)) {
                return Resolution.overwrite();
            }
            return Resolution.pass();
        };
    }

    /**
     * EN: Overwrites the existing target only if sizes differ; otherwise passes.
     * RU: Перезаписывает цель только если размеры файлов различаются; иначе передаёт дальше.
     */
    public static ErrorHandler<TargetAlreadyExistsError> overwriteIfDifferentSize() {
        return (error, ctx) -> error.sourceSize() != error.targetSize()
                ? Resolution.overwrite()
                : Resolution.pass();
    }

    /**
     * EN: Performs fast size check followed by byte-by-byte comparison; if {@code source} and {@code target}
     * are identical, returns {@link Resolution#deleteSource()}, otherwise {@link Resolution#pass()}.
     * <p>
     * RU: Выполняет проверку размера и побайтовое сравнение; если {@code source} и {@code target} полностью
     * идентичны, возвращает {@link Resolution#deleteSource()}, иначе {@link Resolution#pass()}.
     */
    public static ErrorHandler<TargetAlreadyExistsError> deleteSourceIfDuplicate() {
        return (error, ctx) -> {
            if (error.sourceSize() != error.targetSize()) {
                return Resolution.pass();
            }
            if (ctx.areFilesIdentical(error.source(), error.target())) {
                return Resolution.deleteSource();
            }
            return Resolution.pass();
        };
    }

    /**
     * EN: Redirects target to a unique sibling filename with a numeric suffix (e.g. {@code photo (1).jpg}).
     * RU: Перенаправляет цель на уникальное имя с числовым суффиксом (например, {@code photo (1).jpg}).
     */
    public static ErrorHandler<FileError> renameWithNumericSuffix() {
        return (error, ctx) -> {
            Path target = error.target();
            if (target == null || target.getFileName() == null || !ctx.hasRedirectsRemaining()) {
                return Resolution.pass();
            }
            Path parent = target.getParent();
            String[] parts = splitNameAndExtension(target.getFileName().toString());
            for (int i = 1; i <= 10_000; i++) {
                String candidateName = parts[0] + " (" + i + ")" + parts[1];
                Path candidate = parent == null ? Path.of(candidateName) : parent.resolve(candidateName);
                if (!Files.exists(candidate)) {
                    return Resolution.redirectTarget(candidate);
                }
            }
            return Resolution.pass();
        };
    }

    /**
     * EN: Redirects target to a sibling filename with a UTC timestamp suffix (e.g. {@code photo_20261219_210000_123.jpg}).
     * RU: Перенаправляет цель на имя с UTC-меткой времени (например, {@code photo_20261219_210000_123.jpg}).
     */
    public static ErrorHandler<FileError> renameWithTimestampSuffix() {
        return (error, ctx) -> {
            Path target = error.target();
            if (target == null || target.getFileName() == null || !ctx.hasRedirectsRemaining()) {
                return Resolution.pass();
            }
            Path parent = target.getParent();
            String[] parts = splitNameAndExtension(target.getFileName().toString());
            String stamp = TIMESTAMP_FMT.format(Instant.now());
            String candidateName = parts[0] + "_" + stamp + parts[1];
            Path candidate = parent == null ? Path.of(candidateName) : parent.resolve(candidateName);
            int counter = 1;
            while (Files.exists(candidate) && counter <= 1000) {
                candidateName = parts[0] + "_" + stamp + "_" + counter + parts[1];
                candidate = parent == null ? Path.of(candidateName) : parent.resolve(candidateName);
                counter++;
            }
            return Resolution.redirectTarget(candidate);
        };
    }

    /**
     * EN: Clears read-only flag on the existing {@code target} file and retries overwriting.
     * RU: Снимает атрибут read-only с существующего {@code target} и повторяет перезапись.
     */
    public static ErrorHandler<TargetReadOnlyError> clearTargetReadOnlyAndRetry() {
        return (error, ctx) -> {
            if (error.target() == null || !ctx.hasRetriesRemaining()) {
                return Resolution.pass();
            }
            clearReadOnlyAttribute(error.target());
            return Resolution.retry();
        };
    }

    /**
     * EN: Redirects the file into {@code fallbackDir} keeping its filename (useful for disk full or non-writable target).
     * RU: Перенаправляет файл в резервный каталог {@code fallbackDir} с тем же именем (удобно при нехватке места).
     */
    public static ErrorHandler<FileError> redirectTo(Path fallbackDir) {
        Objects.requireNonNull(fallbackDir, "fallbackDir must not be null");
        return (error, ctx) -> {
            if (!ctx.hasRedirectsRemaining()) {
                return Resolution.pass();
            }
            Path nameSource = error.target() != null && error.target().getFileName() != null
                    ? error.target()
                    : error.source();
            if (nameSource == null || nameSource.getFileName() == null) {
                return Resolution.pass();
            }
            Path candidate = fallbackDir.resolve(nameSource.getFileName());
            if (candidate.equals(error.target())) {
                return Resolution.pass();
            }
            return Resolution.redirectTarget(candidate);
        };
    }

    /**
     * EN: Replaces illegal OS filename characters, strips trailing spaces/dots, avoids Windows reserved names,
     * and redirects to the sanitized path.
     * <p>
     * RU: Заменяет запрещённые символы ОС, убирает хвостовые пробелы/точки, избегает зарезервированных имён Windows
     * и перенаправляет на очищенное имя.
     */
    public static ErrorHandler<InvalidTargetNameError> sanitizeFileNameAndRedirect() {
        return (error, ctx) -> {
            Path target = error.target();
            if (target == null || !ctx.hasRedirectsRemaining()) {
                return Resolution.pass();
            }
            String original = error.fileName() != null
                    ? error.fileName()
                    : (target.getFileName() != null ? target.getFileName().toString() : "");
            String sanitized = sanitizeFileName(original);
            if (sanitized.equals(original)) {
                return Resolution.pass();
            }
            Path parent = target.getParent();
            Path newTarget = parent == null ? Path.of(sanitized) : parent.resolve(sanitized);
            return Resolution.redirectTarget(newTarget);
        };
    }

    /**
     * EN: Truncates the target filename stem to fit within {@code maxNameBytes} UTF-8 bytes while preserving
     * the file extension, then redirects to the shortened path.
     * <p>
     * RU: Укорачивает основу имени файла до {@code maxNameBytes} байт в UTF-8 с сохранением расширения
     * и перенаправляет на сокращённый путь.
     */
    public static ErrorHandler<PathTooLongError> truncateFileNameAndRedirect(int maxNameBytes) {
        if (maxNameBytes < 16) {
            throw new IllegalArgumentException("maxNameBytes must be at least 16: " + maxNameBytes);
        }
        return (error, ctx) -> {
            Path target = error.target();
            if (target == null || target.getFileName() == null || !ctx.hasRedirectsRemaining()) {
                return Resolution.pass();
            }
            String original = target.getFileName().toString();
            String truncated = truncateUtf8FileName(original, maxNameBytes);
            if (truncated.equals(original)) {
                return Resolution.pass();
            }
            Path parent = target.getParent();
            Path newTarget = parent == null ? Path.of(truncated) : parent.resolve(truncated);
            return Resolution.redirectTarget(newTarget);
        };
    }

    // ==================== Transfer / Перенос ====================

    /**
     * EN: Deletes the newly committed target if removing the original source failed during {@code MOVE}.
     * RU: Откатывает (удаляет) созданный целевой файл, если при {@code MOVE} не удалось удалить исходник.
     */
    public static ErrorHandler<SourceDeleteAfterMoveError> rollbackTarget() {
        return (error, ctx) -> Resolution.rollbackTarget();
    }

    /**
     * EN: Keeps both the newly committed target copy and the undeleted source, finishing as {@code COPIED_SOURCE_RETAINED}.
     * RU: Оставляет созданную копию и исходник с предупреждением ({@code COPIED_SOURCE_RETAINED}).
     */
    public static ErrorHandler<SourceDeleteAfterMoveError> keepCopy() {
        return (error, ctx) -> {
            LOG.warn("Target committed at {}, but source {} could not be deleted — keeping copy",
                    error.target(), error.source(), error.cause());
            return Resolution.keepCopy();
        };
    }

    /**
     * EN: Logs a warning and proceeds when preserving timestamps/OS attributes fails after copying bytes.
     * RU: Логирует предупреждение и продолжает работу, если не удалось скопировать атрибуты/даты файла.
     */
    public static ErrorHandler<AttributePreservationError> ignoreAttributeError() {
        return (error, ctx) -> {
            LOG.warn("Attribute preservation failed for {} -> {}: {}",
                    error.source(), error.target(), error.message());
            return Resolution.proceed();
        };
    }

    // ==================== Helpers / Вспомогательные методы ====================

    /**
     * EN: Cross-platform helper to clear read-only flags on Windows (DOS attribute) and POSIX (owner write bit).
     * RU: Кроссплатформенное снятие флага read-only на Windows (DOS-атрибут) и POSIX (право записи владельца).
     */
    public static void clearReadOnlyAttribute(Path path) throws IOException {
        boolean cleared = false;
        try {
            Files.setAttribute(path, "dos:readonly", Boolean.FALSE);
            cleared = true;
        } catch (UnsupportedOperationException ignored) {
            // EN: Non-DOS filesystem (Linux/macOS). / RU: Не-DOS файловая система (Linux/macOS).
        }
        try {
            Set<PosixFilePermission> perms = EnumSet.copyOf(Files.getPosixFilePermissions(path));
            if (perms.add(PosixFilePermission.OWNER_WRITE)) {
                Files.setPosixFilePermissions(path, perms);
            }
            cleared = true;
        } catch (UnsupportedOperationException ignored) {
            // EN: Non-POSIX filesystem (Windows). / RU: Не-POSIX файловая система (Windows).
        }
        if (!cleared && !path.toFile().setWritable(true)) {
            throw new IOException("Unable to clear read-only attribute on " + path);
        }
    }

    static String[] splitNameAndExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot > 0 && dot < fileName.length() - 1) {
            return new String[]{fileName.substring(0, dot), fileName.substring(dot)};
        }
        return new String[]{fileName, ""};
    }

    public static String sanitizeFileName(String name) {
        if (name == null || name.isBlank()) {
            return "_unnamed";
        }
        String cleaned = ILLEGAL_FILENAME_CHARS.matcher(name).replaceAll("_");
        while (cleaned.endsWith(".") || cleaned.endsWith(" ")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        if (cleaned.isEmpty()) {
            cleaned = "_unnamed";
        }
        String[] parts = splitNameAndExtension(cleaned);
        if (WINDOWS_RESERVED_NAMES.contains(parts[0].toUpperCase(Locale.ROOT))) {
            cleaned = "_" + cleaned;
        }
        return cleaned;
    }

    public static String truncateUtf8FileName(String fileName, int maxBytes) {
        if (fileName.getBytes(StandardCharsets.UTF_8).length <= maxBytes) {
            return fileName;
        }
        String[] parts = splitNameAndExtension(fileName);
        String stem = parts[0];
        String ext = parts[1];
        byte[] extBytes = ext.getBytes(StandardCharsets.UTF_8);
        int maxStemBytes = maxBytes - extBytes.length;
        if (maxStemBytes <= 0) {
            // EN: Extension itself exceeds limit — truncate whole name cleanly at code-point boundary.
            // RU: Само расширение превышает лимит — обрезаем целиком по границе Unicode code-point.
            return truncateUtf8String(fileName, maxBytes);
        }
        String trimmedStem = truncateUtf8String(stem, maxStemBytes);
        if (trimmedStem.isEmpty()) {
            trimmedStem = "_";
        }
        return trimmedStem + ext;
    }

    private static String truncateUtf8String(String value, int maxBytes) {
        StringBuilder sb = new StringBuilder();
        int used = 0;
        int i = 0;
        while (i < value.length()) {
            int cp = value.codePointAt(i);
            int charCount = Character.charCount(cp);
            String chunk = value.substring(i, i + charCount);
            int bytes = chunk.getBytes(StandardCharsets.UTF_8).length;
            if (used + bytes > maxBytes) {
                break;
            }
            sb.append(chunk);
            used += bytes;
            i += charCount;
        }
        return sb.toString();
    }
}
