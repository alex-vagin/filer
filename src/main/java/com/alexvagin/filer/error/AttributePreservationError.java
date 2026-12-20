package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Non-fatal error raised when preserving timestamps or OS file attributes fails after copying file bytes.
 */
public record AttributePreservationError(
        Path source,
        Path target,
        String message,
        Throwable cause
) implements TransferError {
}
