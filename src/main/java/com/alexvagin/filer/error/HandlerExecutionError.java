package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when a registered {@code ErrorHandler} itself throws an exception or returns an unsupported {@code Resolution}.
 * RU: Возникает, когда сам зарегистрированный {@code ErrorHandler} бросил исключение или вернул недопустимое {@code Resolution}.
 */
public record HandlerExecutionError(
        Path source,
        Path target,
        FileError originalError,
        String message,
        Throwable cause
) implements TransferError {
}
