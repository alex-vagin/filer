package com.alexvagin.filer.error;

/**
 * EN: Extension point for user-defined custom error classes (for example, raised by custom checkers or hooks)
 * that participate in the same {@link com.alexvagin.filer.handler.ErrorHandlerRegistry}.
 * <p>
 * RU: Точка расширения для пользовательских классов ошибок (например, из кастомных чекеров),
 * которые обрабатываются через тот же {@link com.alexvagin.filer.handler.ErrorHandlerRegistry}.
 */
public non-sealed interface CustomFileError extends FileError {
}
