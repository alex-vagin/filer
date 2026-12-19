package com.alexvagin.filer.error;

/**
 * EN: Category of content and extension validation errors raised during the {@code FileChecker} stage.
 * RU: Категория ошибок проверки расширения и целостности содержимого на этапе {@code FileChecker}.
 */
public sealed interface ValidationError extends FileError
        permits UnsupportedExtensionError, CorruptedFileError, CheckerExecutionError {
}
