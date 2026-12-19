package com.alexvagin.filer;

/**
 * EN: Policy defining how {@link Filer} handles symbolic links encountered as {@code source}.
 * RU: Политика обработки символических ссылок, переданных как {@code source}.
 */
public enum SymlinkPolicy {
    /** EN: Follow symlink and operate on its target regular file (default). / RU: Переходить по симлинку и работать с целевым файлом (по умолчанию). */
    FOLLOW,
    /** EN: Skip symbolic links without error ({@link OperationStatus#SKIPPED}). / RU: Пропускать символические ссылки без ошибки ({@link OperationStatus#SKIPPED}). */
    SKIP,
    /** EN: Report a {@link com.alexvagin.filer.error.SymlinkError} to the error handler. / RU: Передавать {@link com.alexvagin.filer.error.SymlinkError} в обработчик ошибок. */
    ERROR
}
