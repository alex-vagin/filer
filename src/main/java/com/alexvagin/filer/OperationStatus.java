package com.alexvagin.filer;

/**
 * EN: Terminal status of a single-file {@link Filer} operation.
 * RU: Итоговый статус операции {@link Filer} над одним файлом.
 */
public enum OperationStatus {
    /** EN: File was moved to the final target path and source was removed. / RU: Файл перемещён по целевому пути, исходник удалён. */
    MOVED,
    /** EN: File was copied to the final target path. / RU: Файл скопирован по целевому пути. */
    COPIED,
    /** EN: File was skipped (matched skip pattern or handler returned SKIP). / RU: Файл пропущен (по паттерну или решению обработчика SKIP). */
    SKIPPED,
    /** EN: Source file was deleted (matched delete pattern or handler returned DELETE_SOURCE). / RU: Исходный файл удалён (по паттерну или решению DELETE_SOURCE). */
    DELETED,
    /** EN: Source file was moved into a quarantine location. / RU: Исходный файл перемещён в карантин. */
    QUARANTINED,
    /** EN: Copy succeeded during MOVE, but source could not be deleted and was kept per KEEP_COPY. / RU: Копия создана при MOVE, но исходник не удалился и оставлен по KEEP_COPY. */
    COPIED_SOURCE_RETAINED,
    /** EN: Newly created target was deleted after source deletion failed (ROLLBACK_TARGET). / RU: Новый целевой файл откачен (удалён) после ошибки удаления исходника. */
    ROLLED_BACK,
    /** EN: Operation failed (handler returned FAIL or an unrecoverable error occurred). / RU: Операция завершилась ошибкой (FAIL или невосстановимый сбой). */
    FAILED,
    /** EN: Operation was cancelled or interrupted before completion. / RU: Операция была отменена или прервана до завершения. */
    CANCELLED;

    /**
     * EN: Returns {@code true} if the file reached its intended destination ({@link #MOVED} or {@link #COPIED}).
     * RU: Возвращает {@code true}, если файл успешно доставлен по назначению ({@link #MOVED} или {@link #COPIED}).
     */
    public boolean isSuccess() {
        return this == MOVED || this == COPIED;
    }
}
