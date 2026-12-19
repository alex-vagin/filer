package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when content validation is enabled, but no {@code FileChecker} is registered for the file's extension.
 * RU: Возникает, когда проверка контента включена, но для расширения файла не зарегистрирован {@code FileChecker}.
 */
public record UnsupportedExtensionError(
        Path source,
        Path target,
        String extension,
        String message
) implements ValidationError {
}
