package com.alexvagin.filer;

import com.alexvagin.filer.error.FileError;
import com.alexvagin.filer.handler.Resolution;

import java.time.Instant;
import java.util.Objects;

/**
 * EN: Immutable audit record of a single error encountered during an operation and the {@link Resolution} applied.
 * RU: Неизменяемая запись об ошибке, возникшей в ходе операции, и применённом решении {@link Resolution}.
 */
public record ErrorEvent(
        FileError error,
        Resolution resolution,
        int attempt,
        Instant timestamp
) {
    public ErrorEvent {
        Objects.requireNonNull(error, "error must not be null");
        Objects.requireNonNull(resolution, "resolution must not be null");
        Objects.requireNonNull(timestamp, "timestamp must not be null");
    }
}
