package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the target parent directory is not writable.
 */
public record TargetNotWritableError(
        Path source,
        Path target,
        Path targetDirectory,
        String message,
        Throwable cause
) implements TargetError {
}
