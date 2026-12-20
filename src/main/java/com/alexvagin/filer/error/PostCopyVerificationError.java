package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when post-copy byte-by-byte verification detects a mismatch between {@code source} and temporary target.
 */
public record PostCopyVerificationError(
        Path source,
        Path target,
        long mismatchOffset,
        String message
) implements TransferError {
}
