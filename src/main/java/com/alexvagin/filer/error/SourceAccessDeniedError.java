package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when OS permissions prevent reading or accessing the source file.
 * RU: Возникает при отсутствии прав ОС на чтение или доступ к исходному файлу.
 */
public record SourceAccessDeniedError(Path source, Path target, String message, Throwable cause) implements SourceError {
}
