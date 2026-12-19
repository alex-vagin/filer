package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the target path or filename exceeds OS/filesystem length limits.
 * RU: Возникает, когда целевой путь или имя файла превышает ограничения длины ОС/ФС.
 */
public record PathTooLongError(
        Path source,
        Path target,
        int actualLength,
        int maxLength,
        String message,
        Throwable cause
) implements TargetError {
}
