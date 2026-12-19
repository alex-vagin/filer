package com.alexvagin.filer;

import com.alexvagin.filer.error.FileError;
import com.alexvagin.filer.handler.Resolution;

import java.nio.file.Path;

/**
 * EN: Optional read-only observability hook for logging, metrics, or progress tracking,
 * decoupled from error-handling decisions.
 * <p>
 * RU: Опциональный read-only слушатель событий для логирования, метрик и прогресса,
 * отделённый от логики принятия решений в обработчиках ошибок.
 */
public interface FilerEventListener {

    /** EN: No-op listener instance. / RU: Пустой слушатель по умолчанию. */
    FilerEventListener NOOP = new FilerEventListener() {};

    /** EN: Called when a single-file operation begins execution. / RU: Вызывается при старте операции над файлом. */
    default void onStart(OperationType type, Path source, Path destination) {
    }

    /** EN: Called whenever an error is handled with a chosen {@link Resolution}. / RU: Вызывается при обработке каждой ошибки с выбранным {@link Resolution}. */
    default void onError(FileError error, Resolution resolution, int attempt) {
    }

    /** EN: Called when a single-file operation finishes with a terminal {@link OperationResult}. / RU: Вызывается по завершении операции с итоговым {@link OperationResult}. */
    default void onComplete(OperationResult result) {
    }
}
