package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised during a {@code MOVE} operation when the source file has the read-only attribute set.
 * RU: Возникает при операции {@code MOVE}, если у исходного файла установлен атрибут read-only.
 */
public record SourceReadOnlyError(Path source, Path target, String message, Throwable cause) implements SourceError {
}
