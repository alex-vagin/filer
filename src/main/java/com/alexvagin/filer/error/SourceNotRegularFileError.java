package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the source path is a directory or special file rather than a regular file.
 */
public record SourceNotRegularFileError(Path source, Path target, String message) implements SourceError {
}
