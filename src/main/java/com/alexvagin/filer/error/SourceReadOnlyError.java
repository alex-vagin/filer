package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised during a {@code MOVE} operation when the source file has the read-only attribute set.
 */
public record SourceReadOnlyError(Path source, Path target, String message, Throwable cause) implements SourceError {
}
