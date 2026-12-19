package com.alexvagin.filer.error;

import java.nio.file.Path;
import java.time.Instant;

/**
 * EN: Raised when the source file size or last-modified timestamp changed while being copied.
 * RU: Возникает, если размер или время изменения исходного файла изменились прямо во время копирования.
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
