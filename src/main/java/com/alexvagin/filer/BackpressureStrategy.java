package com.alexvagin.filer;

/**
 * Policy controlling how {@link Filer} applies backpressure when all concurrency permits
 * are busy and the pending queue reaches {@code maxPendingOperations}.
 */
public enum BackpressureStrategy {
    /**
     * Blocks the submitting thread until a slot in the pending queue opens (default).
     * Naturally throttles fast producers while bounding memory usage.
     */
    BLOCK_CALLER,

    /**
     * Immediately rejects the submission without blocking, routing a
     * {@link com.alexvagin.filer.error.BackpressureRejectedError} through the error handler registry.
     */
    REJECT,

    /**
     * Enqueues operations into an unbounded FIFO queue while still limiting active concurrency
     * to {@code maxConcurrency}. Use carefully with very large file counts.
     */
    UNBOUNDED
}
