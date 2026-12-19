package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the target parent directory is not writable.
 * RU: Возникает, когда каталог назначения недоступен для записи.
 */
public record TargetNotWritableError(
        Path source,
        Path target,
        Path targetDirectory,
        String message,
        Throwable cause
) implements TargetError {
}
