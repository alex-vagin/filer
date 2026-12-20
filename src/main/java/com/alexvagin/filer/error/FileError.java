package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Root sealed interface for all typed errors produced by the {@code Filer} pipeline.
 * Each concrete error class carries structured context so handlers can inspect the failure
 * and return an appropriate {@link com.alexvagin.filer.handler.Resolution}.
 * Users may define additional custom error types by implementing {@link CustomFileError}.
 */
public sealed interface FileError
        permits ArgumentError, SourceError, ValidationError, TargetError, TransferError, CustomFileError {

    /** Source file path involved in the operation (may be null for argument errors). */
    Path source();

    /** Resolved target path involved in the operation (may be null before target resolution). */
    Path target();

    /** Human-readable diagnostic message. */
    String message();

    /** Underlying cause, if any (may be null). */
    default Throwable cause() {
        return null;
    }
}
