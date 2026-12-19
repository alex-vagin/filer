package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Non-fatal error raised when preserving timestamps or OS file attributes fails after copying file bytes.
 * RU: Нефатальная ошибка при сбое переноса дат модификации или атрибутов ОС после копирования байтов файла.
 */
public record AttributePreservationError(
        Path source,
        Path target,
        String message,
        Throwable cause
) implements TransferError {
}
