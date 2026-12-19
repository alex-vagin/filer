package com.alexvagin.filer.error;

/**
 * EN: Category of errors related to the source file (existence, type, symlinks, permissions, lock, size, read-only, delete).
 * RU: Категория ошибок, связанных с исходным файлом (существование, тип, симлинки, права, блокировка, размер, read-only, удаление).
 */
public sealed interface SourceError extends FileError
        permits SourceNotFoundError, SourceNotRegularFileError, SymlinkError, BrokenSymlinkError,
                SourceAccessDeniedError, SourceLockedError, SourceReadOnlyError,
                EmptySourceFileError, SourceTooLargeError, SourceDeleteError {
}
