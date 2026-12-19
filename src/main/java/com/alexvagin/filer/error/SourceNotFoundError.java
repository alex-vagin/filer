package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the source file does not exist.
 * RU: Возникает, когда исходный файл не существует.
 */
public record SourceNotFoundError(Path source, Path target, String message) implements SourceError {
}
