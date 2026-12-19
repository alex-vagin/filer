package com.alexvagin.filer.checkers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * EN: Base class for file content integrity checkers.
 * Implements {@link Predicate} for simple boolean checks and exposes {@link #check(Path)}
 * for detailed diagnostics used by {@code Filer}.
 * <p>
 * RU: Базовый класс для чекеров целостности содержимого файлов.
 * Реализует {@link Predicate} для простых булевых проверок и предоставляет {@link #check(Path)}
 * для детальной диагностики внутри {@code Filer}.
 */
public abstract class FileChecker implements Predicate<Path> {

    private static final Logger LOG = LoggerFactory.getLogger(FileChecker.class);

    /** EN: Default maximum file size accepted by a checker (1 GiB). / RU: Дефолтный лимит размера файла для чекера (1 GiB). */
    public static final long DEFAULT_MAX_BYTES = 1024L * 1024 * 1024;

    private final Set<String> extensions;
    private final long maxBytes;

    protected FileChecker(Collection<String> extensions, long maxBytes) {
        Objects.requireNonNull(extensions, "extensions must not be null");
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive: " + maxBytes);
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String ext : extensions) {
            if (ext != null && !ext.isBlank()) {
                normalized.add(normalizeExtension(ext));
            }
        }
        this.extensions = Collections.unmodifiableSet(normalized);
        this.maxBytes = maxBytes;
    }

    /**
     * EN: Human-readable checker name reported in {@link CheckResult} and errors.
     * RU: Читаемое имя чекера, передаваемое в {@link CheckResult} и объекты ошибок.
     */
    public String name() {
        return getClass().getSimpleName();
    }

    /**
     * EN: Returns normalized lowercase file extensions supported by this checker (without leading dot).
     * RU: Возвращает нормализованные расширения файлов в нижнем регистре (без ведущей точки).
     */
    public Set<String> supportedExtensions() {
        return extensions;
    }

    /**
     * EN: Returns maximum file size in bytes accepted by this checker.
     * RU: Возвращает максимальный размер файла в байтах, принимаемый чекером.
     */
    public long maxBytes() {
        return maxBytes;
    }

    /**
     * EN: Performs full content integrity validation and returns a structured {@link CheckResult}.
     * RU: Выполняет полную проверку целостности содержимого и возвращает {@link CheckResult}.
     */
    public abstract CheckResult check(Path path);

    @Override
    public boolean test(final Path path) {
        return check(path).isValid();
    }

    /**
     * EN: Checks whether the file's extension matches one of this checker's supported extensions.
     * RU: Проверяет, входит ли расширение файла в список поддерживаемых чекером.
     */
    public boolean isSupportedExtension(final Path path) {
        if (path == null) {
            return false;
        }
        String fileExtension = getFileExtension(path);
        return !fileExtension.isEmpty() && extensions.contains(fileExtension);
    }

    /**
     * EN: Runs basic path pre-checks (null, existence, regular file, size bounds, extension).
     * Returns {@code null} if all pre-checks pass, or a non-valid {@link CheckResult} otherwise.
     * <p>
     * RU: Выполняет базовые предпроверки пути (null, существование, обычный файл, размер, расширение).
     * Возвращает {@code null}, если всё в порядке, иначе невалидный {@link CheckResult}.
     */
    protected CheckResult validateBasicPath(final Path path) {
        if (path == null) {
            LOG.error("{}: path is null", name());
            return CheckResult.corrupted(name(), "Path is null");
        }
        if (!Files.exists(path)) {
            LOG.error("{}: file {} does not exist", name(), path);
            return CheckResult.executionError(name(), "File does not exist: " + path, null);
        }
        if (!Files.isRegularFile(path)) {
            LOG.error("{}: not a regular file: {}", name(), path);
            return CheckResult.corrupted(name(), "Not a regular file: " + path);
        }
        try {
            long size = Files.size(path);
            if (size <= 0) {
                LOG.error("{}: empty file {}", name(), path);
                return CheckResult.corrupted(name(), "Empty file: " + path);
            }
            if (size > maxBytes) {
                LOG.error("{}: file {} is too large (limit={}, actual={})", name(), path, maxBytes, size);
                return CheckResult.corrupted(name(),
                        "File exceeds checker size limit (" + size + " > " + maxBytes + " bytes)");
            }
        } catch (IOException e) {
            LOG.error("{}: unable to read file size for {}", name(), path, e);
            return CheckResult.executionError(name(), "Unable to read file size: " + e.getMessage(), e);
        }
        if (!extensions.isEmpty() && !isSupportedExtension(path)) {
            String ext = getFileExtension(path);
            LOG.error("{}: extension '{}' is not in allowed list {}", name(), ext, extensions);
            return CheckResult.corrupted(name(), "Unsupported extension '" + ext + "'");
        }
        return null;
    }

    /**
     * EN: Extracts the lowercase file extension without leading dot, or empty string if absent.
     * RU: Извлекает расширение файла в нижнем регистре без точки либо пустую строку, если расширения нет.
     */
    public static String getFileExtension(final Path path) {
        if (path == null || path.getFileName() == null) {
            return "";
        }
        String fileName = path.getFileName().toString();
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex > 0 && dotIndex < fileName.length() - 1) {
            return fileName.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
        }
        return "";
    }

    /**
     * EN: Normalizes an extension string by stripping any leading dot and converting to lowercase.
     * RU: Нормализует расширение: убирает ведущую точку и приводит к нижнему регистру.
     */
    public static String normalizeExtension(final String extension) {
        String trimmed = extension.trim();
        if (trimmed.startsWith(".")) {
            trimmed = trimmed.substring(1);
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }
}
