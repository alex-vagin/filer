package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the file exceeds the target filesystem's single-file size limit (e.g. 4 GiB on FAT32).
 */
public record TargetFileSizeLimitError(
        Path source,
        Path target,
        long fileSize,
        String message,
        Throwable cause
) implements TargetError {
}
