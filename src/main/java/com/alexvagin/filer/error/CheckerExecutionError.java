package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * Raised when running a {@code FileChecker} fails due to a technical/environmental issue (e.g. missing {@code ffmpeg}).
 */
public record CheckerExecutionError(
        Path source,
        Path target,
        String checkerName,
        String message,
        Throwable cause
) implements ValidationError {
}
