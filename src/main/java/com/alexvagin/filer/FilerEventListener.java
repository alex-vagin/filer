package com.alexvagin.filer;

import com.alexvagin.filer.error.FileError;
import com.alexvagin.filer.handler.Resolution;

import java.nio.file.Path;

/**
 * Optional read-only observability hook for logging, metrics, or progress tracking,
 * decoupled from error-handling decisions.
 */
public interface FilerEventListener {

    /** No-op listener instance. */
    FilerEventListener NOOP = new FilerEventListener() {};

    /** Called when a single-file operation begins execution. */
    default void onStart(OperationType type, Path source, Path destination) {
    }

    /** Called whenever an error is handled with a chosen {@link Resolution}. */
    default void onError(FileError error, Resolution resolution, int attempt) {
    }

    /** Called when a single-file operation finishes with a terminal {@link OperationResult}. */
    default void onComplete(OperationResult result) {
    }
}
