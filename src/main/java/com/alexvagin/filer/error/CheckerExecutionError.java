package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Raised when running a {@code FileChecker} fails due to a technical/environmental issue (e.g. missing {@code ffmpeg}).
 * RU: Возникает при техническом сбое запуска {@code FileChecker} (например, отсутствует {@code ffmpeg} или сбой I/O).
 */
public record CheckerExecutionError(
        Path source,
        Path target,
        String checkerName,
        String message,
        Throwable cause
) implements ValidationError {
}
