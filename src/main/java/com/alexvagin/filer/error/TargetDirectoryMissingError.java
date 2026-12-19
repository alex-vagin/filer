package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when the parent directory of {@code target} does not exist.
 * RU: Возникает, когда родительский каталог {@code target} не существует.
 */
public record TargetDirectoryMissingError(
        Path source,
        Path target,
        Path missingDirectory,
        String message
) implements TargetError {
}
