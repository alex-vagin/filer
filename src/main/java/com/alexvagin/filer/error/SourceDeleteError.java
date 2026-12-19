package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when deleting a source file matched by a deletion pattern fails.
 * RU: Возникает при сбое удаления исходного файла, совпавшего с паттерном удаления.
 */
public record SourceDeleteError(Path source, Path target, String message, Throwable cause) implements SourceError {
}
