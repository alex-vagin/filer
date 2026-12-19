package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised on an I/O failure during file copying, moving, or atomic rename that did not map to a more specific error.
 * RU: Возникает при ошибке I/O во время копирования, перемещения или переименования, не попавшей в более специфичный класс.
 */
public record FileTransferError(Path source, Path target, String message, Throwable cause) implements TransferError {
}
