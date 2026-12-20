package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the resolved {@code target} path already exists as a directory and cannot be overwritten by a file.
 */
public record TargetIsDirectoryError(Path source, Path target, String message) implements TargetError {
}
