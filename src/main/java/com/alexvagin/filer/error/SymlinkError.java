package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the source path is a symbolic link and {@code SymlinkPolicy.ERROR} is configured.
 * RU: Возникает, когда исходный файл — символическая ссылка и выбрана политика {@code SymlinkPolicy.ERROR}.
 */
public record SymlinkError(Path source, Path target, Path linkTarget, String message) implements SourceError {
}
