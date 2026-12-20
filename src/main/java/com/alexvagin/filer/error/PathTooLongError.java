package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the target path or filename exceeds OS/filesystem length limits.
 */
public record PathTooLongError(
        Path source,
        Path target,
        int actualLength,
        int maxLength,
        String message,
        Throwable cause
) implements TargetError {
}
