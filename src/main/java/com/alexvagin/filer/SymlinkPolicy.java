package com.alexvagin.filer;

/**
 * Policy defining how {@link Filer} handles symbolic links encountered as {@code source}.
 */
public enum SymlinkPolicy {
    /** Follow symlink and operate on its target regular file (default). */
    FOLLOW,
    /** Skip symbolic links without error ({@link OperationStatus#SKIPPED}). */
    SKIP,
    /** Report a {@link com.alexvagin.filer.error.SymlinkError} to the error handler. */
    ERROR
}
