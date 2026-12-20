package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when OS permissions prevent reading or accessing the source file.
 */
public record SourceAccessDeniedError(Path source, Path target, String message, Throwable cause) implements SourceError {
}
