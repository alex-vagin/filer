package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the file exceeds the target filesystem's single-file size limit (e.g. 4 GiB on FAT32).
 * RU: Возникает, когда размер файла превышает лимит целевой ФС (например, 4 GiB на FAT32).
 */
public record TargetFileSizeLimitError(
        Path source,
        Path target,
        long fileSize,
        String message,
        Throwable cause
) implements TargetError {
}
