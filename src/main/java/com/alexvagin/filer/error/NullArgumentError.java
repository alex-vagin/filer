package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when a required path argument ({@code source} or {@code destination}) is {@code null}.
 * RU: Возникает, когда обязательный аргумент пути ({@code source} или {@code destination}) равен {@code null}.
 */
public record NullArgumentError(Path source, Path target, String parameterName, String message) implements ArgumentError {
}
