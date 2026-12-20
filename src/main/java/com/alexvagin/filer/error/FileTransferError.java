package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised on an I/O failure during file copying, moving, or atomic rename that did not map to a more specific error.
 */
public record FileTransferError(Path source, Path target, String message, Throwable cause) implements TransferError {
}
