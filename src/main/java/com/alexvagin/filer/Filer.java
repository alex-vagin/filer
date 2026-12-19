package com.alexvagin.filer;

import com.alexvagin.filer.checkers.FileChecker;
import com.alexvagin.filer.checkers.FileCheckerRegistry;
import com.alexvagin.filer.error.AttributePreservationError;
import com.alexvagin.filer.error.FileError;
import com.alexvagin.filer.handler.ErrorHandler;
import com.alexvagin.filer.handler.ErrorHandlerRegistry;
import com.alexvagin.filer.handler.Handlers;
import com.alexvagin.filer.internal.AsyncConcurrencyGate;
import com.alexvagin.filer.internal.FileOperationPipeline;
import com.alexvagin.filer.internal.FileOperationPipeline.TargetMode;

import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * EN: Main entry point of the Filer library. Provides non-blocking, single-file {@code copy} and {@code move}
 * operations with built-in concurrency limiting / backpressure, adaptive block-aligned async I/O,
 * content validation, and extensible per-error-class handlers.
 * <p>
 * Create an instance via {@link #builder()} — every option has a sensible default, so
 * {@code Filer.builder().build()} returns a ready-to-use instance.
 * <p>
 * RU: Главный класс библиотеки Filer. Предоставляет неблокирующие операции {@code copy} и {@code move}
 * для одного файла со встроенным лимитом параллелизма и backpressure, адаптивным асинхронным I/O,
 * валидацией содержимого и расширяемыми обработчиками для каждого класса ошибок.
 * <p>
 * Создаётся через {@link #builder()} — у всех полей есть значения по умолчанию, поэтому
 * {@code Filer.builder().build()} сразу даёт полнофункциональный экземпляр.
 */
public final class Filer implements AutoCloseable {

    /** EN: Default maximum concurrent copy/move operations. / RU: Дефолтный лимит одновременных операций копирования/перемещения. */
    public static final int DEFAULT_MAX_CONCURRENCY = 5;
    /** EN: Default pending queue capacity for backpressure. / RU: Дефолтный размер очереди ожидания для backpressure. */
    public static final int DEFAULT_MAX_PENDING_OPERATIONS = 1024;
    /** EN: Default maximum retries per failing step. / RU: Дефолтный лимит повторов на один шаг. */
    public static final int DEFAULT_MAX_RETRIES = 3;
    /** EN: Default maximum target redirects per file. / RU: Дефолтный лимит перенаправлений цели на один файл. */
    public static final int DEFAULT_MAX_REDIRECTS = 10;

    private final Path sourceBaseDir;
    private final Path destinationBaseDir;
    private final int maxConcurrency;
    private final int maxPendingOperations;
    private final BackpressureStrategy backpressureStrategy;
    private final AsyncConcurrencyGate gate;
    private final FileOperationPipeline pipeline;

    private Filer(Builder b) {
        this.sourceBaseDir = b.sourceBaseDir;
        this.destinationBaseDir = b.destinationBaseDir;
        this.maxConcurrency = b.maxConcurrency;
        this.maxPendingOperations = b.maxPendingOperations;
        this.backpressureStrategy = b.backpressureStrategy;

        ErrorHandlerRegistry.Builder handlerBuilder = ErrorHandlerRegistry.builder()
                .defaultHandler(b.defaultErrorHandler);
        // EN: Default non-fatal handling for attribute preservation unless user explicitly overrode it.
        // RU: По умолчанию ошибка переноса атрибутов нефатальна, если пользователь не переопределил обработчик.
        if (!b.attributeErrorHandlerCustomized) {
            handlerBuilder.register(AttributePreservationError.class, Handlers.ignoreAttributeError());
        }
        b.errorHandlers.forEach((cls, handler) -> registerUnchecked(handlerBuilder, cls, handler));

        FileCheckerRegistry checkerRegistry = b.checkerRegistry != null
                ? b.checkerRegistry
                : b.checkerBuilder.build();

        this.gate = new AsyncConcurrencyGate(maxConcurrency, maxPendingOperations, backpressureStrategy);
        FileOperationPipeline.Config config = new FileOperationPipeline.Config(
                sourceBaseDir,
                destinationBaseDir,
                b.bufferSizePolicy,
                b.maxFileSize,
                b.allowEmptyFiles,
                b.checkContent,
                b.verifyAfterCopy,
                b.preserveAttributes,
                b.diskSpaceReserveBytes,
                b.maxRetries,
                b.maxRedirects,
                b.strictWindowsPathLength,
                b.symlinkPolicy,
                b.failExceptionally,
                b.deletePredicate,
                b.skipPredicate,
                checkerRegistry,
                handlerBuilder.build(),
                b.eventListener
        );
        this.pipeline = new FileOperationPipeline(config, gate);
    }

    @SuppressWarnings("unchecked")
    private static <E extends FileError> void registerUnchecked(
            ErrorHandlerRegistry.Builder builder,
            Class<? extends FileError> cls,
            ErrorHandler<? extends FileError> handler
    ) {
        builder.register((Class<E>) cls, (ErrorHandler<E>) handler);
    }

    /**
     * EN: Creates a new fluent {@link Builder} initialized with default settings.
     * RU: Создаёт новый {@link Builder} со значениями по умолчанию для всех параметров.
     */
    public static Builder builder() {
        return new Builder();
    }

    // ==================== Copy / Move API ====================

    /**
     * EN: Non-blocking copy of a single file. If {@code destination} is an existing directory,
     * places the copy inside it using {@code source}'s filename; otherwise treats {@code destination} as target file path.
     * <p>
     * RU: Неблокирующее копирование одного файла. Если {@code destination} — существующий каталог,
     * файл копируется внутрь него с исходным именем; иначе {@code destination} трактуется как целевой файл.
     */
    public CompletableFuture<OperationResult> copy(Path source, Path destination) {
        return submit(OperationType.COPY, source, destination, TargetMode.AUTO);
    }

    /**
     * EN: Non-blocking move of a single file. If {@code destination} is an existing directory,
     * moves the file into it using {@code source}'s filename; otherwise treats {@code destination} as target file path.
     * <p>
     * RU: Неблокирующее перемещение одного файла. Если {@code destination} — существующий каталог,
     * файл переносится внутрь него с исходным именем; иначе {@code destination} трактуется как целевой файл.
     */
    public CompletableFuture<OperationResult> move(Path source, Path destination) {
        return submit(OperationType.MOVE, source, destination, TargetMode.AUTO);
    }

    /**
     * EN: Non-blocking copy explicitly treating {@code targetDirectory} as a directory (even if it does not exist yet).
     * RU: Неблокирующее копирование с явной трактовкой {@code targetDirectory} как каталога (даже если он ещё не создан).
     */
    public CompletableFuture<OperationResult> copyToDirectory(Path source, Path targetDirectory) {
        return submit(OperationType.COPY, source, targetDirectory, TargetMode.TO_DIRECTORY);
    }

    /**
     * EN: Non-blocking move explicitly treating {@code targetDirectory} as a directory (even if it does not exist yet).
     * RU: Неблокирующее перемещение с явной трактовкой {@code targetDirectory} как каталога (даже если он ещё не создан).
     */
    public CompletableFuture<OperationResult> moveToDirectory(Path source, Path targetDirectory) {
        return submit(OperationType.MOVE, source, targetDirectory, TargetMode.TO_DIRECTORY);
    }

    /**
     * EN: Non-blocking copy explicitly treating {@code targetFile} as the exact destination file path.
     * RU: Неблокирующее копирование с явной трактовкой {@code targetFile} как конечного пути файла.
     */
    public CompletableFuture<OperationResult> copyToFile(Path source, Path targetFile) {
        return submit(OperationType.COPY, source, targetFile, TargetMode.TO_FILE);
    }

    /**
     * EN: Non-blocking move explicitly treating {@code targetFile} as the exact destination file path.
     * RU: Неблокирующее перемещение с явной трактовкой {@code targetFile} как конечного пути файла.
     */
    public CompletableFuture<OperationResult> moveToFile(Path source, Path targetFile) {
        return submit(OperationType.MOVE, source, targetFile, TargetMode.TO_FILE);
    }

    /**
     * EN: Convenience overload when both {@code sourceBaseDir} and {@code destinationBaseDir} are configured:
     * copies {@code sourceBaseDir.resolve(relativePath)} to {@code destinationBaseDir.resolve(relativePath)}.
     * <p>
     * RU: Удобная перегрузка при заданных {@code sourceBaseDir} и {@code destinationBaseDir}:
     * копирует {@code sourceBaseDir.resolve(relativePath)} в {@code destinationBaseDir.resolve(relativePath)}.
     */
    public CompletableFuture<OperationResult> copy(Path relativePath) {
        requireBothBaseDirs();
        return submit(OperationType.COPY, relativePath, relativePath, TargetMode.TO_FILE);
    }

    /**
     * EN: Convenience overload when both {@code sourceBaseDir} and {@code destinationBaseDir} are configured:
     * moves {@code sourceBaseDir.resolve(relativePath)} to {@code destinationBaseDir.resolve(relativePath)}.
     * <p>
     * RU: Удобная перегрузка при заданных {@code sourceBaseDir} и {@code destinationBaseDir}:
     * перемещает {@code sourceBaseDir.resolve(relativePath)} в {@code destinationBaseDir.resolve(relativePath)}.
     */
    public CompletableFuture<OperationResult> move(Path relativePath) {
        requireBothBaseDirs();
        return submit(OperationType.MOVE, relativePath, relativePath, TargetMode.TO_FILE);
    }

    private void requireBothBaseDirs() {
        if (sourceBaseDir == null || destinationBaseDir == null) {
            throw new FilerException(
                    "Both sourceBaseDir and destinationBaseDir must be configured to use single-argument copy/move");
        }
    }

    private CompletableFuture<OperationResult> submit(
            OperationType opType,
            Path source,
            Path destination,
            TargetMode mode
    ) {
        return gate.submit(
                cancelled -> pipeline.execute(opType, source, destination, mode, cancelled),
                () -> pipeline.handleBackpressureRejection(opType, source, destination, maxConcurrency, maxPendingOperations),
                () -> new OperationResult(
                        OperationStatus.CANCELLED, opType, source, destination, List.of(), Duration.ZERO, null, null)
        );
    }

    // ==================== Inspection & Lifecycle ====================

    public Path sourceBaseDir() {
        return sourceBaseDir;
    }

    public Path destinationBaseDir() {
        return destinationBaseDir;
    }

    public int maxConcurrency() {
        return maxConcurrency;
    }

    public int maxPendingOperations() {
        return maxPendingOperations;
    }

    public BackpressureStrategy backpressureStrategy() {
        return backpressureStrategy;
    }

    /** EN: Returns current number of actively running copy/move operations. / RU: Текущее число активно выполняющихся операций. */
    public int activeOperations() {
        return gate.activeOperations();
    }

    /** EN: Returns current number of queued operations waiting for a concurrency slot. / RU: Текущее число операций в очереди ожидания. */
    public int pendingOperations() {
        return gate.pendingOperations();
    }

    @Override
    public void close() {
        gate.close();
    }

    // ==================== Builder ====================

    /**
     * EN: Fluent builder for {@link Filer}. All options have safe defaults.
     * RU: Fluent-строитель для {@link Filer}. У всех параметров есть безопасные значения по умолчанию.
     */
    public static final class Builder {
        private Path sourceBaseDir;
        private Path destinationBaseDir;
        private int maxConcurrency = DEFAULT_MAX_CONCURRENCY;
        private int maxPendingOperations = DEFAULT_MAX_PENDING_OPERATIONS;
        private BackpressureStrategy backpressureStrategy = BackpressureStrategy.BLOCK_CALLER;
        private BufferSizePolicy bufferSizePolicy = BufferSizePolicy.auto();
        private long maxFileSize = Long.MAX_VALUE;
        private boolean allowEmptyFiles = true;
        private boolean checkContent = false;
        private boolean verifyAfterCopy = false;
        private boolean preserveAttributes = true;
        private long diskSpaceReserveBytes = 0L;
        private int maxRetries = DEFAULT_MAX_RETRIES;
        private int maxRedirects = DEFAULT_MAX_REDIRECTS;
        private boolean strictWindowsPathLength = false;
        private SymlinkPolicy symlinkPolicy = SymlinkPolicy.FOLLOW;
        private boolean failExceptionally = false;
        private Predicate<Path> deletePredicate;
        private Predicate<Path> skipPredicate;
        private FileCheckerRegistry checkerRegistry;
        private final FileCheckerRegistry.Builder checkerBuilder = FileCheckerRegistry.builder();
        private final java.util.Map<Class<? extends FileError>, ErrorHandler<? extends FileError>> errorHandlers =
                new java.util.LinkedHashMap<>();
        private ErrorHandler<FileError> defaultErrorHandler = Handlers.failFast();
        private boolean attributeErrorHandlerCustomized = false;
        private FilerEventListener eventListener = FilerEventListener.NOOP;

        private Builder() {
        }

        /** EN: Sets optional base directory for resolving relative source paths. / RU: Задаёт опциональный базовый каталог для относительных путей источника. */
        public Builder sourceBaseDir(Path sourceBaseDir) {
            this.sourceBaseDir = sourceBaseDir;
            return this;
        }

        /** EN: Sets optional base directory for resolving relative destination paths. / RU: Задаёт опциональный базовый каталог для относительных путей назначения. */
        public Builder destinationBaseDir(Path destinationBaseDir) {
            this.destinationBaseDir = destinationBaseDir;
            return this;
        }

        /** EN: Sets max concurrent copy/move operations (default: 5). / RU: Задаёт максимум одновременных операций (по умолчанию: 5). */
        public Builder maxConcurrency(int maxConcurrency) {
            if (maxConcurrency < 1) {
                throw new IllegalArgumentException("maxConcurrency must be >= 1: " + maxConcurrency);
            }
            this.maxConcurrency = maxConcurrency;
            return this;
        }

        /** EN: Sets pending queue capacity for backpressure (default: 1024). / RU: Задаёт размер очереди ожидания backpressure (по умолчанию: 1024). */
        public Builder maxPendingOperations(int maxPendingOperations) {
            if (maxPendingOperations < 0) {
                throw new IllegalArgumentException("maxPendingOperations must be >= 0: " + maxPendingOperations);
            }
            this.maxPendingOperations = maxPendingOperations;
            return this;
        }

        /** EN: Sets backpressure strategy when queue is full (default: {@link BackpressureStrategy#BLOCK_CALLER}). / RU: Задаёт стратегию backpressure (по умолчанию: {@link BackpressureStrategy#BLOCK_CALLER}). */
        public Builder backpressureStrategy(BackpressureStrategy strategy) {
            this.backpressureStrategy = Objects.requireNonNull(strategy, "strategy must not be null");
            return this;
        }

        /** EN: Sets I/O buffer size policy (default: {@link BufferSizePolicy#auto()}). / RU: Задаёт стратегию размера I/O буфера (по умолчанию: {@link BufferSizePolicy#auto()}). */
        public Builder bufferSizePolicy(BufferSizePolicy policy) {
            this.bufferSizePolicy = Objects.requireNonNull(policy, "policy must not be null");
            return this;
        }

        /** EN: Convenience setter for a fixed I/O buffer size in bytes. / RU: Удобный метод для задания фиксированного размера I/O буфера в байтах. */
        public Builder bufferSize(int bytes) {
            return bufferSizePolicy(BufferSizePolicy.fixed(bytes));
        }

        /** EN: Sets maximum allowed source file size in bytes (default: unlimited). / RU: Задаёт максимальный допустимый размер исходного файла в байтах. */
        public Builder maxFileSize(long maxFileSize) {
            if (maxFileSize <= 0) {
                throw new IllegalArgumentException("maxFileSize must be > 0: " + maxFileSize);
            }
            this.maxFileSize = maxFileSize;
            return this;
        }

        /** EN: Controls whether 0-byte files are allowed (default: {@code true}). / RU: Разрешать ли пустые файлы 0 байт (по умолчанию: {@code true}). */
        public Builder allowEmptyFiles(boolean allowEmptyFiles) {
            this.allowEmptyFiles = allowEmptyFiles;
            return this;
        }

        /** EN: Enables or disables {@link FileChecker} content validation (default: {@code false}). / RU: Включает или отключает проверку содержимого через {@link FileChecker}. */
        public Builder checkContent(boolean checkContent) {
            this.checkContent = checkContent;
            return this;
        }

        /** EN: Enables or disables post-copy byte-by-byte verification (default: {@code false}). / RU: Включает или отключает побайтовую верификацию после копирования. */
        public Builder verifyAfterCopy(boolean verifyAfterCopy) {
            this.verifyAfterCopy = verifyAfterCopy;
            return this;
        }

        /** EN: Enables or disables preserving timestamps and OS attributes on copy/cross-FS move (default: {@code true}). / RU: Сохранять ли даты и атрибуты файла при копировании (по умолчанию: {@code true}). */
        public Builder preserveAttributes(boolean preserveAttributes) {
            this.preserveAttributes = preserveAttributes;
            return this;
        }

        /** EN: Extra free disk space margin required in addition to file size (default: 0). / RU: Дополнительный резерв свободного места на диске поверх размера файла (по умолчанию: 0). */
        public Builder diskSpaceReserveBytes(long reserveBytes) {
            if (reserveBytes < 0) {
                throw new IllegalArgumentException("diskSpaceReserveBytes must be >= 0: " + reserveBytes);
            }
            this.diskSpaceReserveBytes = reserveBytes;
            return this;
        }

        /** EN: Maximum retries allowed per failing step (default: 3). / RU: Максимум повторов на один шаг (по умолчанию: 3). */
        public Builder maxRetries(int maxRetries) {
            if (maxRetries < 0) {
                throw new IllegalArgumentException("maxRetries must be >= 0: " + maxRetries);
            }
            this.maxRetries = maxRetries;
            return this;
        }

        /** EN: Maximum target redirects allowed per file operation (default: 10). / RU: Максимум перенаправлений целевого пути на один файл (по умолчанию: 10). */
        public Builder maxRedirects(int maxRedirects) {
            if (maxRedirects < 0) {
                throw new IllegalArgumentException("maxRedirects must be >= 0: " + maxRedirects);
            }
            this.maxRedirects = maxRedirects;
            return this;
        }

        /** EN: Enables strict Windows 260-char MAX_PATH pre-flight validation (default: {@code false}). / RU: Включает строгую предпроверку лимита Windows MAX_PATH 260 символов. */
        public Builder strictWindowsPathLength(boolean strict) {
            this.strictWindowsPathLength = strict;
            return this;
        }

        /** EN: Sets symlink handling policy (default: {@link SymlinkPolicy#FOLLOW}). / RU: Задаёт политику обработки симлинков (по умолчанию: {@link SymlinkPolicy#FOLLOW}). */
        public Builder symlinkPolicy(SymlinkPolicy policy) {
            this.symlinkPolicy = Objects.requireNonNull(policy, "policy must not be null");
            return this;
        }

        /**
         * EN: If {@code true}, failed operations complete the returned future exceptionally with {@link FilerException};
         * if {@code false} (default), they complete normally with {@link OperationStatus#FAILED}.
         * <p>
         * RU: Если {@code true}, неуспешная операция завершает future исключением {@link FilerException};
         * если {@code false} (по умолчанию) — возвращает {@link OperationResult} со статусом {@link OperationStatus#FAILED}.
         */
        public Builder failExceptionally(boolean failExceptionally) {
            this.failExceptionally = failExceptionally;
            return this;
        }

        // --- Delete & Skip patterns / Паттерны удаления и пропуска ---

        /** EN: Deletes source files matching any of the given glob filename patterns (e.g. {@code "*.tmp"}, {@code "Thumbs.db"}). / RU: Удаляет исходные файлы, имя которых совпало с одной из glob-масок. */
        public Builder deleteIfNameMatchesGlob(String... globPatterns) {
            for (String glob : globPatterns) {
                deleteIf(globNamePredicate(glob));
            }
            return this;
        }

        /** EN: Deletes source files whose filename matches the given regular expression. / RU: Удаляет исходные файлы, чьё имя совпадает с регулярным выражением. */
        public Builder deleteIfNameMatchesRegex(String regex) {
            return deleteIf(regexNamePredicate(regex));
        }

        /** EN: Adds a custom predicate deciding whether a source file should be deleted instead of copied/moved. / RU: Добавляет произвольный предикат для автоматического удаления исходного файла. */
        public Builder deleteIf(Predicate<Path> predicate) {
            Objects.requireNonNull(predicate, "predicate must not be null");
            this.deletePredicate = this.deletePredicate == null ? predicate : this.deletePredicate.or(predicate);
            return this;
        }

        /** EN: Skips source files matching any of the given glob filename patterns (e.g. {@code "*.part"}). / RU: Пропускает исходные файлы, имя которых совпало с одной из glob-масок. */
        public Builder skipIfNameMatchesGlob(String... globPatterns) {
            for (String glob : globPatterns) {
                skipIf(globNamePredicate(glob));
            }
            return this;
        }

        /** EN: Skips source files whose filename matches the given regular expression. / RU: Пропускает исходные файлы, чьё имя совпадает с регулярным выражением. */
        public Builder skipIfNameMatchesRegex(String regex) {
            return skipIf(regexNamePredicate(regex));
        }

        /** EN: Adds a custom predicate deciding whether a source file should be skipped. / RU: Добавляет произвольный предикат для пропуска исходного файла. */
        public Builder skipIf(Predicate<Path> predicate) {
            Objects.requireNonNull(predicate, "predicate must not be null");
            this.skipPredicate = this.skipPredicate == null ? predicate : this.skipPredicate.or(predicate);
            return this;
        }

        // --- Checkers / Чекеры содержимого ---

        /** EN: Registers a {@link FileChecker} for all of its supported extensions. / RU: Регистрирует {@link FileChecker} для всех его расширений. */
        public Builder registerChecker(FileChecker checker) {
            this.checkerRegistry = null;
            this.checkerBuilder.register(checker);
            return this;
        }

        /** EN: Registers a {@link FileChecker} for one explicit extension. / RU: Регистрирует {@link FileChecker} для конкретного расширения. */
        public Builder registerChecker(String extension, FileChecker checker) {
            this.checkerRegistry = null;
            this.checkerBuilder.register(extension, checker);
            return this;
        }

        /** EN: Replaces the checker registry with a pre-built {@link FileCheckerRegistry}. / RU: Устанавливает готовый реестр чекеров {@link FileCheckerRegistry}. */
        public Builder checkerRegistry(FileCheckerRegistry registry) {
            this.checkerRegistry = Objects.requireNonNull(registry, "registry must not be null");
            return this;
        }

        // --- Error Handlers / Обработчики ошибок ---

        /**
         * EN: Registers an error handler for a specific {@link FileError} class, category interface, or {@code FileError.class}.
         * RU: Регистрирует обработчик для конкретного класса {@link FileError}, категории или {@code FileError.class}.
         */
        public <E extends FileError> Builder onError(Class<E> errorType, ErrorHandler<? super E> handler) {
            Objects.requireNonNull(errorType, "errorType must not be null");
            Objects.requireNonNull(handler, "handler must not be null");
            if (errorType == AttributePreservationError.class) {
                this.attributeErrorHandlerCustomized = true;
            }
            @SuppressWarnings("unchecked")
            ErrorHandler<E> typed = (ErrorHandler<E>) handler;
            this.errorHandlers.put(errorType, typed);
            return this;
        }

        /** EN: Sets the global fallback error handler (default: {@link Handlers#failFast()}). / RU: Задаёт глобальный fallback-обработчик (по умолчанию: {@link Handlers#failFast()}). */
        public Builder defaultErrorHandler(ErrorHandler<FileError> handler) {
            this.defaultErrorHandler = Objects.requireNonNull(handler, "handler must not be null");
            return this;
        }

        /** EN: Registers a read-only event listener for observability/logging/metrics. / RU: Регистрирует read-only слушатель событий для логов и метрик. */
        public Builder listener(FilerEventListener listener) {
            this.eventListener = Objects.requireNonNull(listener, "listener must not be null");
            return this;
        }

        public Filer build() {
            return new Filer(this);
        }

        private static Predicate<Path> globNamePredicate(String glob) {
            Objects.requireNonNull(glob, "glob must not be null");
            PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + glob);
            return path -> path != null && path.getFileName() != null && matcher.matches(path.getFileName());
        }

        private static Predicate<Path> regexNamePredicate(String regex) {
            Objects.requireNonNull(regex, "regex must not be null");
            Pattern pattern = Pattern.compile(regex);
            return path -> path != null && path.getFileName() != null
                    && pattern.matcher(path.getFileName().toString()).matches();
        }
    }
}
