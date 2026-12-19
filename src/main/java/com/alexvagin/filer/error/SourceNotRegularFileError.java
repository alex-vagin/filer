package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the source path is a directory or special file rather than a regular file.
 * RU: Возникает, когда исходный путь является каталогом или спецфайлом, а не обычным файлом.
 */
public record SourceNotRegularFileError(Path source, Path target, String message) implements SourceError {
}
