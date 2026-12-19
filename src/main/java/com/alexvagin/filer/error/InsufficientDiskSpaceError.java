package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the destination filesystem lacks enough usable space (plus reserve) for the file.
 * RU: Возникает при нехватке свободного места (с учётом резерва) на целевой файловой системе.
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
