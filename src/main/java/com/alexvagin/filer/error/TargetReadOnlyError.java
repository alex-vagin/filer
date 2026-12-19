package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when attempting to overwrite an existing read-only target file.
 * RU: Возникает при попытке перезаписать существующий целевой файл с атрибутом read-only.
 */
public record TargetReadOnlyError(Path source, Path target, String message, Throwable cause) implements TargetError {
}
