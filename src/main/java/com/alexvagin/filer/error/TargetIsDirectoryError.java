package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the resolved {@code target} path already exists as a directory and cannot be overwritten by a file.
 * RU: Возникает, когда по вычисленному пути {@code target} уже существует каталог (перезаписать каталог файлом нельзя).
 */
public record TargetIsDirectoryError(Path source, Path target, String message) implements TargetError {
}
