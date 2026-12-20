package com.alexvagin.filer.error;

/**
 * Category of content and extension validation errors raised during the {@code FileChecker} stage.
 */
public sealed interface ValidationError extends FileError
        permits UnsupportedExtensionError, CorruptedFileError, CheckerExecutionError {
}
