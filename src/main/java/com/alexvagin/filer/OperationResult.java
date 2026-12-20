package com.alexvagin.filer;

import com.alexvagin.filer.error.FileError;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable outcome of a single-file {@link Filer#copy} or {@link Filer#move} operation,
 * including status, resolved source/target paths, full history of handled errors, duration, and failure details.
 */
public record OperationResult(
        OperationStatus status,
        OperationType operationType,
        Path source,
        Path target,
        List<ErrorEvent> events,
        Duration duration,
        FileError terminalError,
        Throwable failureCause
) {
    public OperationResult {
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(operationType, "operationType must not be null");
        events = events == null ? List.of() : List.copyOf(events);
        duration = duration == null ? Duration.ZERO : duration;
    }

    public boolean isSuccess() {
        return status.isSuccess();
    }

    public boolean isFailed() {
        return status == OperationStatus.FAILED;
    }

    public Optional<FileError> lastError() {
        if (terminalError != null) {
            return Optional.of(terminalError);
        }
        return events.isEmpty() ? Optional.empty() : Optional.of(events.getLast().error());
    }
}
