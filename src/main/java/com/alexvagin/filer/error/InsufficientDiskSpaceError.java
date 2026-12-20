package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the destination filesystem lacks enough usable space (plus reserve) for the file.
 */
public record InsufficientDiskSpaceError(
        Path source,
        Path target,
        long requiredBytes,
        long availableBytes,
        String message,
        Throwable cause
) implements TargetError {
}
