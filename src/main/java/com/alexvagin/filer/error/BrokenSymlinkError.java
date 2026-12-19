package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the source path is a symbolic link whose target does not exist.
 * RU: Возникает, когда исходный путь — битая символическая ссылка (цель ссылки не существует).
 */
public record BrokenSymlinkError(Path source, Path target, Path linkTarget, String message) implements SourceError {
}
