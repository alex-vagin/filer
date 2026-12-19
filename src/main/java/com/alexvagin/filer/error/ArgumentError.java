package com.alexvagin.filer.error;

/**
 * EN: Category of errors occurring before file I/O starts (invalid arguments, same-file conflict, backpressure rejection).
 * RU: Категория ошибок до начала файлового I/O (некорректные аргументы, совпадение source и target, отказ backpressure).
 */
public sealed interface ArgumentError extends FileError
        permits NullArgumentError, SameFileError, BackpressureRejectedError {
}
