package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when a {@code FileChecker} reports that the source file content is corrupted or invalid.
 */
public record CorruptedFileError(
        Path source,
        Path target,
        String checkerName,
        String message,
        Throwable cause
) implements ValidationError {
}
