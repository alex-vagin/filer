package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when attempting to overwrite an existing read-only target file.
 */
public record TargetReadOnlyError(Path source, Path target, String message, Throwable cause) implements TargetError {
}
