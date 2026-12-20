package com.alexvagin.filer.error;

import java.nio.file.Path;
import java.time.Instant;

/**
 * Raised when the target file already exists. Carries size and modification timestamps of both files.
 */
public record TargetAlreadyExistsError(
        Path source,
        Path target,
        long sourceSize,
        long targetSize,
        Instant sourceLastModified,
        Instant targetLastModified,
        String message
) implements TargetError {
}
