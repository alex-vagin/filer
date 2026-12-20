package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the target file is temporarily locked by another process.
 */
public record TargetLockedError(Path source, Path target, String message, Throwable cause) implements TargetError {
}
