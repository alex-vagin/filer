package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the source file is temporarily locked by another process (e.g. Windows sharing violation).
 * RU: Возникает, когда исходный файл временно заблокирован другим процессом (например, sharing violation на Windows).
 */
public record SourceLockedError(Path source, Path target, String message, Throwable cause) implements SourceError {
}
