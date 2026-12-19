package com.alexvagin.filer.error;

import java.nio.file.Path;

/**
 * EN: Root sealed interface for all typed errors produced by the {@code Filer} pipeline.
 * Each concrete error class carries structured context so handlers can inspect the failure
 * and return an appropriate {@link com.alexvagin.filer.handler.Resolution}.
 * Users may define additional custom error types by implementing {@link CustomFileError}.
 * <p>
 * RU: Корневой sealed-интерфейс для всех типизированных ошибок пайплайна {@code Filer}.
 * Каждый конкретный класс ошибки хранит структурированный контекст для принятия решения
 * в обработчике ({@link com.alexvagin.filer.handler.Resolution}).
 * Для пользовательских типов ошибок предусмотрен интерфейс {@link CustomFileError}.
 */
public sealed interface FileError
        permits ArgumentError, SourceError, ValidationError, TargetError, TransferError, CustomFileError {

    /** EN: Source file path involved in the operation (may be null for argument errors). / RU: Путь к исходному файлу (может быть null при ошибках аргументов). */
    Path source();

    /** EN: Resolved target path involved in the operation (may be null before target resolution). / RU: Целевой путь (может быть null до этапа вычисления цели). */
    Path target();

    /** EN: Human-readable diagnostic message. / RU: Читаемое диагностическое сообщение. */
    String message();

    /** EN: Underlying cause, if any (may be null). / RU: Исходное исключение-причина, если есть (может быть null). */
    default Throwable cause() {
        return null;
    }
}
