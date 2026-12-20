package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when concurrency slots and pending queue are full under {@code BackpressureStrategy.REJECT}.
 */
public record BackpressureRejectedError(
        Path source,
        Path target,
        int maxConcurrency,
        int maxPendingOperations,
        String message
) implements ArgumentError {
}
