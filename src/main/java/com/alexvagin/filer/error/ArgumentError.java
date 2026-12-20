package com.alexvagin.filer.error;

/**
 * Category of errors occurring before file I/O starts (invalid arguments, same-file conflict, backpressure rejection).
 */
public sealed interface ArgumentError extends FileError
        permits NullArgumentError, SameFileError, BackpressureRejectedError {
}
