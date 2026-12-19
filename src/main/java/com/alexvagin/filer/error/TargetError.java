package com.alexvagin.filer.error;

/**
 * EN: Category of errors related to the target path, directory, conflicts, permissions, or disk capacity.
 * RU: Категория ошибок, связанных с целевым путём, каталогом, коллизиями, правами записи или местом на диске.
 */
public sealed interface TargetError extends FileError
        permits PathTooLongError, InvalidTargetNameError, TargetDirectoryMissingError,
                TargetNotWritableError, TargetIsDirectoryError, TargetAlreadyExistsError,
                TargetReadOnlyError, TargetLockedError, InsufficientDiskSpaceError,
                TargetFileSizeLimitError {
}
