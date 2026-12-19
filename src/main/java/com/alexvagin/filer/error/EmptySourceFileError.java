package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the source file is empty (0 bytes) and empty files are disallowed.
 * RU: Возникает, когда исходный файл пуст (0 байт), а пустые файлы запрещены настройками.
 */
public record EmptySourceFileError(Path source, Path target, String message) implements SourceError {
}
