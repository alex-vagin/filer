package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised during {@code MOVE} when the target file was committed safely, but deleting the original source failed.
 */
public record SourceDeleteAfterMoveError(
        Path source,
        Path target,
        String message,
        Throwable cause
) implements TransferError {
}
