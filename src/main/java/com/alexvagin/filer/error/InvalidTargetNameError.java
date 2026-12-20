package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the target filename contains illegal characters or reserved OS names.
 */
public record InvalidTargetNameError(
        Path source,
        Path target,
        String fileName,
        String message,
        Throwable cause
) implements TargetError {
}
