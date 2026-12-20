package com.alexvagin.filer;

/**
 * Terminal status of a single-file {@link Filer} operation.
 */
public enum OperationStatus {
    /** File was moved to the final target path and source was removed. */
    MOVED,
    /** File was copied to the final target path. */
    COPIED,
    /** File was skipped (matched skip pattern or handler returned SKIP). */
    SKIPPED,
    /** Source file was deleted (matched delete pattern or handler returned DELETE_SOURCE). */
    DELETED,
    /** Source file was moved into a quarantine location. */
    QUARANTINED,
    /** Copy succeeded during MOVE, but source could not be deleted and was kept per KEEP_COPY. */
    COPIED_SOURCE_RETAINED,
    /** Newly created target was deleted after source deletion failed (ROLLBACK_TARGET). */
    ROLLED_BACK,
    /** Operation failed (handler returned FAIL or an unrecoverable error occurred). */
    FAILED,
    /** Operation was cancelled or interrupted before completion. */
    CANCELLED;

    /**
     * Returns {@code true} if the file reached its intended destination ({@link #MOVED} or {@link #COPIED}).
     */
    public boolean isSuccess() {
        return this == MOVED || this == COPIED;
    }
}
