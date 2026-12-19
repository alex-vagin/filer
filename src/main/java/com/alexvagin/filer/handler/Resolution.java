package com.alexvagin.filer.handler;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;

/**
 * EN: Sealed hierarchy of structured decisions returned by an {@link ErrorHandler}
 * instructing the {@code Filer} pipeline how to respond to a {@link com.alexvagin.filer.error.FileError}.
 * <p>
 * RU: Sealed-иерархия структурированных решений, возвращаемых {@link ErrorHandler},
 * указывающих пайплайну {@code Filer}, как отреагировать на ошибку {@link com.alexvagin.filer.error.FileError}.
 */
public sealed interface Resolution
        permits Resolution.Pass,
                Resolution.Proceed,
                Resolution.Overwrite,
                Resolution.Retry,
                Resolution.RetryAfter,
                Resolution.RedirectTarget,
                Resolution.Quarantine,
                Resolution.DeleteSource,
                Resolution.DegradeToCopy,
                Resolution.RollbackTarget,
                Resolution.KeepCopy,
                Resolution.Skip,
                Resolution.Fail {

    /** EN: Decline handling and delegate to the next chained/fallback handler. / RU: Передать обработку следующему обработчику в цепочке или fallback. */
    record Pass() implements Resolution {}

    /** EN: Ignore this non-fatal condition/warning and proceed to the next stage. / RU: Игнорировать нефатальную проверку/предупреждение и продолжить далее. */
    record Proceed() implements Resolution {}

    /** EN: Overwrite the existing target file. / RU: Перезаписать существующий целевой файл. */
    record Overwrite() implements Resolution {}

    /** EN: Immediately retry the current step (subject to {@code maxRetries}). / RU: Немедленно повторить текущий шаг (в пределах {@code maxRetries}). */
    record Retry() implements Resolution {}

    /** EN: Retry the current step after a non-blocking delay (subject to {@code maxRetries}). / RU: Повторить текущий шаг после неблокирующей задержки (в пределах {@code maxRetries}). */
    record RetryAfter(Duration delay) implements Resolution {
        public RetryAfter {
            Objects.requireNonNull(delay, "delay must not be null");
            if (delay.isNegative()) {
                throw new IllegalArgumentException("delay must not be negative: " + delay);
            }
        }
    }

    /** EN: Change target path and re-run Target validation (Stage 4), subject to {@code maxRedirects}. / RU: Сменить целевой путь и повторно пройти этап 4 (в пределах {@code maxRedirects}). */
    record RedirectTarget(Path newTarget) implements Resolution {
        public RedirectTarget {
            Objects.requireNonNull(newTarget, "newTarget must not be null");
        }
    }

    /** EN: Move the source file to a quarantine path and finish as {@code QUARANTINED}. / RU: Переместить исходный файл в карантин и завершить со статусом {@code QUARANTINED}. */
    record Quarantine(Path quarantineTarget) implements Resolution {
        public Quarantine {
            Objects.requireNonNull(quarantineTarget, "quarantineTarget must not be null");
        }
    }

    /** EN: Delete the source file and finish as {@code DELETED}. / RU: Удалить исходный файл и завершить со статусом {@code DELETED}. */
    record DeleteSource() implements Resolution {}

    /** EN: Switch the current {@code MOVE} operation into {@code COPY} and continue. / RU: Перевести текущую операцию {@code MOVE} в режим {@code COPY} и продолжить. */
    record DegradeToCopy() implements Resolution {}

    /** EN: Delete the newly created target file after source removal failed and finish as {@code ROLLED_BACK}. / RU: Удалить созданный целевой файл после сбоя удаления исходника ({@code ROLLED_BACK}). */
    record RollbackTarget() implements Resolution {}

    /** EN: Keep the committed target copy and source file, finishing as {@code COPIED_SOURCE_RETAINED}. / RU: Оставить и копию, и исходник, завершив со статусом {@code COPIED_SOURCE_RETAINED}. */
    record KeepCopy() implements Resolution {}

    /** EN: Skip this file without modifying source or target ({@code SKIPPED}). / RU: Пропустить файл без изменений ({@code SKIPPED}). */
    record Skip() implements Resolution {}

    /** EN: Fail this operation ({@code FAILED} or {@code FilerException} if configured). / RU: Завершить операцию с ошибкой ({@code FAILED} или {@code FilerException}). */
    record Fail(Throwable cause) implements Resolution {}

    // --- Factory helpers / Фабричные методы ---

    static Resolution pass() {
        return PassInstance.VALUE;
    }

    static Resolution proceed() {
        return ProceedInstance.VALUE;
    }

    static Resolution overwrite() {
        return OverwriteInstance.VALUE;
    }

    static Resolution retry() {
        return RetryInstance.VALUE;
    }

    static Resolution retryAfter(Duration delay) {
        return delay == null || delay.isZero() ? retry() : new RetryAfter(delay);
    }

    static Resolution redirectTarget(Path newTarget) {
        return new RedirectTarget(newTarget);
    }

    static Resolution quarantine(Path quarantineTarget) {
        return new Quarantine(quarantineTarget);
    }

    static Resolution deleteSource() {
        return DeleteSourceInstance.VALUE;
    }

    static Resolution degradeToCopy() {
        return DegradeToCopyInstance.VALUE;
    }

    static Resolution rollbackTarget() {
        return RollbackTargetInstance.VALUE;
    }

    static Resolution keepCopy() {
        return KeepCopyInstance.VALUE;
    }

    static Resolution skip() {
        return SkipInstance.VALUE;
    }

    static Resolution fail() {
        return FailInstance.EMPTY;
    }

    static Resolution fail(Throwable cause) {
        return cause == null ? FailInstance.EMPTY : new Fail(cause);
    }

    final class PassInstance { static final Pass VALUE = new Pass(); }
    final class ProceedInstance { static final Proceed VALUE = new Proceed(); }
    final class OverwriteInstance { static final Overwrite VALUE = new Overwrite(); }
    final class RetryInstance { static final Retry VALUE = new Retry(); }
    final class DeleteSourceInstance { static final DeleteSource VALUE = new DeleteSource(); }
    final class DegradeToCopyInstance { static final DegradeToCopy VALUE = new DegradeToCopy(); }
    final class RollbackTargetInstance { static final RollbackTarget VALUE = new RollbackTarget(); }
    final class KeepCopyInstance { static final KeepCopy VALUE = new KeepCopy(); }
    final class SkipInstance { static final Skip VALUE = new Skip(); }
    final class FailInstance { static final Fail EMPTY = new Fail(null); }
}
