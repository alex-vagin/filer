package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the source path is a symbolic link and {@code SymlinkPolicy.ERROR} is configured.
 */
public record SymlinkError(Path source, Path target, Path linkTarget, String message) implements SourceError {
}
