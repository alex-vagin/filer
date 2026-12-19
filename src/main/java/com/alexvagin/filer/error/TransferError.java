package com.alexvagin.filer.error;

/**
 * EN: Category of errors occurring during file transfer, verification, attribute copy, commit, cleanup, or handler execution.
 * RU: Категория ошибок во время переноса файла, верификации, копирования атрибутов, фиксации, удаления source или сбоя обработчика.
 */
public sealed interface TransferError extends FileError
        permits FileTransferError, SourceModifiedDuringTransferError, PostCopyVerificationError,
                AttributePreservationError, SourceDeleteAfterMoveError, HandlerExecutionError {
}
