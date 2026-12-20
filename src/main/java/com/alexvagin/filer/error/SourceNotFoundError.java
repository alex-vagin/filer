package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the source file does not exist.
 */
public record SourceNotFoundError(Path source, Path target, String message) implements SourceError {
}
