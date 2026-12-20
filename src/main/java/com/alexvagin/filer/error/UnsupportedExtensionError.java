package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when content validation is enabled, but no {@code FileChecker} is registered for the file's extension.
 */
public record UnsupportedExtensionError(
        Path source,
        Path target,
        String extension,
        String message
) implements ValidationError {
}
