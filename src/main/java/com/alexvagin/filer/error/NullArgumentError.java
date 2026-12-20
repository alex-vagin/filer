package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when a required path argument ({@code source} or {@code destination}) is {@code null}.
 */
public record NullArgumentError(Path source, Path target, String parameterName, String message) implements ArgumentError {
}
