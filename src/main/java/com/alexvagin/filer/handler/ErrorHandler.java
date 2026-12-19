package com.alexvagin.filer.handler;

import com.alexvagin.filer.error.FileError;

import java.util.Objects;

/**
 * EN: Functional interface for handling a specific {@link FileError} class (or category).
 * Handlers may throw checked exceptions — the pipeline catches them safely and translates them into
 * {@link com.alexvagin.filer.error.HandlerExecutionError}.
 * <p>
 * RU: Функциональный интерфейс обработчика конкретного класса (или категории) ошибок {@link FileError}.
 * Обработчик может бросать исключения — пайплайн безопасно перехватывает их и оборачивает в
 * {@link com.alexvagin.filer.error.HandlerExecutionError}.
 *
 * @param <E> EN: error type handled / RU: тип обрабатываемой ошибки
 */
@FunctionalInterface
public interface ErrorHandler<E extends FileError> {

    /**
     * EN: Inspects the error and context and returns a {@link Resolution}.
     * Return {@link Resolution#pass()} to delegate to the next handler in chain or fallback.
     * <p>
     * RU: Анализирует ошибку и контекст и возвращает решение {@link Resolution}.
     * Возврат {@link Resolution#pass()} передаёт управление следующему обработчику в цепочке.
     */
    Resolution handle(E error, ErrorContext context) throws Exception;

    /**
     * EN: Chains a fallback handler that executes if this handler returns {@code null} or {@link Resolution#pass()}.
     * RU: Присоединяет резервный обработчик, который вызывается, если текущий вернул {@code null} или {@link Resolution#pass()}.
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
