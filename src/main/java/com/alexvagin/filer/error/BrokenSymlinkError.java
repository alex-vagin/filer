package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when the source path is a symbolic link whose target does not exist.
 */
public record BrokenSymlinkError(Path source, Path target, Path linkTarget, String message) implements SourceError {
}
