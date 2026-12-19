package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when post-copy byte-by-byte verification detects a mismatch between {@code source} and temporary target.
 * RU: Возникает, когда побайтовая верификация после копирования обнаружила расхождение между {@code source} и временным файлом.
 */
public record PostCopyVerificationError(
        Path source,
        Path target,
        long mismatchOffset,
        String message
) implements TransferError {
}
