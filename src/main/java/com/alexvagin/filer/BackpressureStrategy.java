package com.alexvagin.filer;

/**
 * EN: Policy controlling how {@link Filer} applies backpressure when all concurrency permits
 * are busy and the pending queue reaches {@code maxPendingOperations}.
 * <p>
 * RU: Политика поведения backpressure в {@link Filer}, когда все слоты параллелизма заняты
 * и очередь ожидания достигла {@code maxPendingOperations}.
 */
public enum BackpressureStrategy {
    /**
     * EN: Blocks the submitting thread until a slot in the pending queue opens (default).
     * Naturally throttles fast producers while bounding memory usage.
     * <p>
     * RU: Блокирует вызывающий поток до освобождения места в очереди ожидания (по умолчанию).
     * Естественно тормозит быстрый продюсер и ограничивает потребление памяти.
     */
    BLOCK_CALLER,

    /**
     * EN: Immediately rejects the submission without blocking, routing a
     * {@link com.alexvagin.filer.error.BackpressureRejectedError} through the error handler registry.
     * <p>
     * RU: Немедленно отклоняет задачу без блокировки, передавая
     * {@link com.alexvagin.filer.error.BackpressureRejectedError} в реестр обработчиков.
     */
    REJECT,

    /**
     * EN: Enqueues operations into an unbounded FIFO queue while still limiting active concurrency
     * to {@code maxConcurrency}. Use carefully with very large file counts.
     * <p>
     * RU: Ставит задачи в неограниченную неблокирующую FIFO-очередь, сохраняя лимит активных операций
     * {@code maxConcurrency}. Использовать осторожно при миллионах файлов.
     */
    UNBOUNDED
}
