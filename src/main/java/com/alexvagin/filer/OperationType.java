package com.alexvagin.filer;

/**
 * EN: Type of single-file operation executed by {@link Filer}.
 * RU: Тип операции с одним файлом, выполняемой {@link Filer}.
 */
public enum OperationType {
    /** EN: Copy source file to destination, keeping the source intact. / RU: Копирование файла с сохранением исходного файла. */
    COPY,
    /** EN: Move source file to destination and delete source upon success. / RU: Перемещение файла с удалением исходного файла после успеха. */
    MOVE
}
