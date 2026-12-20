package com.alexvagin.filer.error;

/**
 * Category of errors related to the source file (existence, type, symlinks, permissions, lock, size, read-only, delete).
 */
public sealed interface SourceError extends FileError
        permits SourceNotFoundError, SourceNotRegularFileError, SymlinkError, BrokenSymlinkError,
                SourceAccessDeniedError, SourceLockedError, SourceReadOnlyError,
                EmptySourceFileError, SourceTooLargeError, SourceDeleteError {
}
