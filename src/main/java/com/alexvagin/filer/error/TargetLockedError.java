package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the target file is temporarily locked by another process.
 * RU: Возникает, когда целевой файл временно заблокирован другим процессом.
 */
public record TargetLockedError(Path source, Path target, String message, Throwable cause) implements TargetError {
}
