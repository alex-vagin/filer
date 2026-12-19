package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when a {@code FileChecker} reports that the source file content is corrupted or invalid.
 * RU: Возникает, когда {@code FileChecker} определяет, что содержимое исходного файла повреждено или невалидно.
 */
public record CorruptedFileError(
        Path source,
        Path target,
        String checkerName,
        String message,
        Throwable cause
) implements ValidationError {
}
