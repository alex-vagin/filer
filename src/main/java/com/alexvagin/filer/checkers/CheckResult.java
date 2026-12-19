package com.alexvagin.filer.checkers;

import java.util.Objects;

/**
 * EN: Structured result of a {@link FileChecker} content validation run.
 * Distinguishes valid files, corrupted content, and technical checker execution errors.
 * <p>
 * RU: Структурированный результат проверки содержимого файла через {@link FileChecker}.
 * Разделяет валидные файлы, повреждённое содержимое и технические сбои самого чекера.
 */
public record CheckResult(
        Status status,
        String checkerName,
        String message,
        Throwable cause
) {
    /**
     * EN: Outcome status of content validation.
     * RU: Статус результата проверки содержимого.
     */
    public enum Status {
        /** EN: File content passed validation. / RU: Содержимое файла прошло проверку. */
        VALID,
        /** EN: File content is corrupted or unsupported. / RU: Содержимое файла повреждено или невалидно. */
        CORRUPTED,
        /** EN: Technical error prevented validation from completing. / RU: Технический сбой помешал выполнить проверку. */
        EXECUTION_ERROR
    }

    public CheckResult {
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(checkerName, "checkerName must not be null");
        message = message == null ? "" : message;
    }

    public static CheckResult valid(String checkerName) {
        return new CheckResult(Status.VALID, checkerName, "OK", null);
    }

    public static CheckResult valid(String checkerName, String message) {
        return new CheckResult(Status.VALID, checkerName, message, null);
    }

    public static CheckResult corrupted(String checkerName, String message) {
        return new CheckResult(Status.CORRUPTED, checkerName, message, null);
    }

    public static CheckResult corrupted(String checkerName, String message, Throwable cause) {
        return new CheckResult(Status.CORRUPTED, checkerName, message, cause);
    }

    public static CheckResult executionError(String checkerName, String message, Throwable cause) {
        return new CheckResult(Status.EXECUTION_ERROR, checkerName, message, cause);
    }

    public boolean isValid() {
        return status == Status.VALID;
    }

    public boolean isCorrupted() {
        return status == Status.CORRUPTED;
    }

    public boolean isExecutionError() {
        return status == Status.EXECUTION_ERROR;
    }
}
