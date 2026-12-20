package com.alexvagin.filer.error;

/**
 * Category of errors related to the target path, directory, conflicts, permissions, or disk capacity.
 */
public sealed interface TargetError extends FileError
        permits PathTooLongError, InvalidTargetNameError, TargetDirectoryMissingError,
                TargetNotWritableError, TargetIsDirectoryError, TargetAlreadyExistsError,
                TargetReadOnlyError, TargetLockedError, InsufficientDiskSpaceError,
                TargetFileSizeLimitError {
}
