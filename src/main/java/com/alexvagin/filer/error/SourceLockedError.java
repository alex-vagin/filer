package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the source file is temporarily locked by another process (e.g. Windows sharing violation).
 */
public record SourceLockedError(Path source, Path target, String message, Throwable cause) implements SourceError {
}
