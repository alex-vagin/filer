package com.alexvagin.filer.error;

import java.nio.file.Path;
import java.time.Instant;

/**
 * Raised when the source file size or last-modified timestamp changed while being copied.
 */
public record SourceModifiedDuringTransferError(
        Path source,
        Path target,
        long initialSize,
        long currentSize,
        Instant initialLastModified,
        Instant currentLastModified,
        String message
) implements TransferError {
}
