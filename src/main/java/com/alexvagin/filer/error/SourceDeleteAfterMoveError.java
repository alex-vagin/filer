package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised during {@code MOVE} when the target file was committed safely, but deleting the original source failed.
 * RU: Возникает при {@code MOVE}, когда целевой файл уже зафиксирован, но исходный файл не удалось удалить.
 */
public record SourceDeleteAfterMoveError(
        Path source,
        Path target,
        String message,
        Throwable cause
) implements TransferError {
}
