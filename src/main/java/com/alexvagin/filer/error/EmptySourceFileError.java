package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the source file is empty (0 bytes) and empty files are disallowed.
 */
public record EmptySourceFileError(Path source, Path target, String message) implements SourceError {
}
