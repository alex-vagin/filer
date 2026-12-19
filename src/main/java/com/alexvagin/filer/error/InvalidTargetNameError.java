package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the target filename contains illegal characters or reserved OS names.
 * RU: Возникает, когда имя целевого файла содержит запрещённые символы или зарезервированное имя ОС.
 */
public record InvalidTargetNameError(
        Path source,
        Path target,
        String fileName,
        String message,
        Throwable cause
) implements TargetError {
}
