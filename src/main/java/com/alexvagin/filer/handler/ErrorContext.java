package com.alexvagin.filer.handler;

import com.alexvagin.filer.ErrorEvent;
import com.alexvagin.filer.OperationType;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * EN: Immutable execution context passed to {@link ErrorHandler#handle}, providing attempt counters,
 * redirect budget, operation metadata, error history, and async byte-comparison helper.
 * <p>
 * RU: Неизменяемый контекст выполнения, передаваемый в {@link ErrorHandler#handle}: счётчики попыток,
 * лимит перенаправлений, метаданные операции, история ошибок и помощник побайтового сравнения файлов.
 */
public final class ErrorContext {

    @FunctionalInterface
    public interface ByteComparator {
        boolean areIdentical(Path first, Path second) throws IOException;
    }

    private final OperationType operationType;
    private final Path source;
    private final Path originalDestination;
    private final Path currentTarget;
    private final int attempt;
    private final int maxRetries;
    private final int redirectCount;
    private final int maxRedirects;
    private final List<ErrorEvent> history;
    private final ByteComparator byteComparator;

    public ErrorContext(
            OperationType operationType,
            Path source,
            Path originalDestination,
            Path currentTarget,
            int attempt,
            int maxRetries,
            int redirectCount,
            int maxRedirects,
            List<ErrorEvent> history,
            ByteComparator byteComparator
    ) {
        this.operationType = Objects.requireNonNull(operationType, "operationType must not be null");
        this.source = source;
        this.originalDestination = originalDestination;
        this.currentTarget = currentTarget;
        this.attempt = attempt;
        this.maxRetries = maxRetries;
        this.redirectCount = redirectCount;
        this.maxRedirects = maxRedirects;
        this.history = history == null ? List.of() : List.copyOf(history);
        this.byteComparator = Objects.requireNonNull(byteComparator, "byteComparator must not be null");
    }

    public OperationType operationType() {
        return operationType;
    }

    public Path source() {
        return source;
    }

    public Path originalDestination() {
        return originalDestination;
    }

    public Path currentTarget() {
        return currentTarget;
    }

    /** EN: 1-based attempt number for the current failing step. / RU: Номер текущей попытки шага (начиная с 1). */
    public int attempt() {
        return attempt;
    }

    public int maxRetries() {
        return maxRetries;
    }

    public boolean hasRetriesRemaining() {
        return attempt <= maxRetries;
    }

    public int redirectCount() {
        return redirectCount;
    }

    public int maxRedirects() {
        return maxRedirects;
    }

    public boolean hasRedirectsRemaining() {
        return redirectCount < maxRedirects;
    }

    public List<ErrorEvent> history() {
        return history;
    }

    /**
     * EN: Compares two files byte-by-byte using the library's block-aligned {@code AsynchronousFileChannel} comparator.
     * RU: Сравнивает два файла побайтово через встроенный {@code AsynchronousFileChannel}-компаратор с выравниванием по блоку ФС.
     */
    public boolean areFilesIdentical(Path first, Path second) throws IOException {
        return byteComparator.areIdentical(first, second);
    }
}
