package com.alexvagin.filer.handler;

import com.alexvagin.filer.error.FileError;

import java.util.Objects;

/**
 * Functional interface for handling a specific {@link FileError} class (or category).
 * Handlers may throw checked exceptions — the pipeline catches them safely and translates them into
 * {@link com.alexvagin.filer.error.HandlerExecutionError}.
 * @param <E> error type handled
 */
@FunctionalInterface
public interface ErrorHandler<E extends FileError> {

    /**
     * Inspects the error and context and returns a {@link Resolution}.
     * Return {@link Resolution#pass()} to delegate to the next handler in chain or fallback.
     */
    Resolution handle(E error, ErrorContext context) throws Exception;

    /**
     * Chains a fallback handler that executes if this handler returns {@code null} or {@link Resolution#pass()}.
     */
    default ErrorHandler<E> orElse(ErrorHandler<? super E> fallback) {
        Objects.requireNonNull(fallback, "fallback must not be null");
        return (error, context) -> {
            Resolution res = this.handle(error, context);
            if (res == null || res instanceof Resolution.Pass) {
                return fallback.handle(error, context);
            }
            return res;
        };
    }
}
