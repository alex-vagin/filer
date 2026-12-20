package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the source file size exceeds the configured {@code maxFileSize}.
 */
public record SourceTooLargeError(
        Path source,
        Path target,
        long actualSize,
        long maxAllowedSize,
        String message
) implements SourceError {
}
