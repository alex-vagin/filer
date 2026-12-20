package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when {@code source} and {@code target} refer to the exact same file (excluding case-only renames).
 */
public record SameFileError(Path source, Path target, String message) implements ArgumentError {
}
