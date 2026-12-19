package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when {@code source} and {@code target} refer to the exact same file (excluding case-only renames).
 * RU: Возникает, когда {@code source} и {@code target} указывают на один и тот же файл (кроме смены регистра имени).
 */
public record SameFileError(Path source, Path target, String message) implements ArgumentError {
}
