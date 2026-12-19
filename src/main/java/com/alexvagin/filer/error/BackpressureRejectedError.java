package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when concurrency slots and pending queue are full under {@code BackpressureStrategy.REJECT}.
 * RU: Возникает при переполнении очереди ожидания и лимита параллелизма при стратегии {@code BackpressureStrategy.REJECT}.
 */
public record BackpressureRejectedError(
        Path source,
        Path target,
        int maxConcurrency,
        int maxPendingOperations,
        String message
) implements ArgumentError {
}
