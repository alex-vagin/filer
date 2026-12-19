package com.alexvagin.filer;

import com.alexvagin.filer.error.FileError;

/**
 * EN: Unchecked exception thrown when {@code failExceptionally(true)} is enabled and an operation fails,
 * or on invalid {@link Filer} configuration/lifecycle usage.
 * <p>
 * RU: Непроверяемое исключение, выбрасываемое при сбое операции с включённым {@code failExceptionally(true)},
 * либо при некорректной конфигурации/жизненном цикле {@link Filer}.
 */
public class FilerException extends RuntimeException {

    private final FileError fileError;
    private final OperationResult result;

    public FilerException(String message) {
        super(message);
        this.fileError = null;
        this.result = null;
    }

    public FilerException(String message, Throwable cause) {
        super(message, cause);
        this.fileError = null;
        this.result = null;
    }

    public FilerException(OperationResult result) {
        super(buildMessage(result), result != null ? result.failureCause() : null);
        this.result = result;
        this.fileError = result != null ? result.terminalError() : null;
    }

    private static String buildMessage(OperationResult result) {
        if (result == null) {
            return "File operation failed";
        }
        if (result.terminalError() != null) {
            return result.terminalError().getClass().getSimpleName() + ": " + result.terminalError().message();
        }
        return "File operation finished with status " + result.status();
    }

    public FileError fileError() {
        return fileError;
    }

    public OperationResult result() {
        return result;
    }
}
