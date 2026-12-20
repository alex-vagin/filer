package com.alexvagin.filer;

/**
 * Type of single-file operation executed by {@link Filer}.
 */
public enum OperationType {
    /** Copy source file to destination, keeping the source intact. */
    COPY,
    /** Move source file to destination and delete source upon success. */
    MOVE
}
