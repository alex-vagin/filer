package com.alexvagin.filer.error;

/**
 * Category of errors occurring during file transfer, verification, attribute copy, commit, cleanup, or handler execution.
 */
public sealed interface TransferError extends FileError
        permits FileTransferError, SourceModifiedDuringTransferError, PostCopyVerificationError,
                AttributePreservationError, SourceDeleteAfterMoveError, HandlerExecutionError {
}
