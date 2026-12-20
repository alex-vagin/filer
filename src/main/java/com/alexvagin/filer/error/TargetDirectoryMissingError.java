package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the parent directory of {@code target} does not exist.
 */
public record TargetDirectoryMissingError(
        Path source,
        Path target,
        Path missingDirectory,
        String message
) implements TargetError {
}
