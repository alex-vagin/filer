package com.alexvagin.filer.internal;

import com.alexvagin.filer.BufferSizePolicy;
import com.alexvagin.filer.ErrorEvent;
import com.alexvagin.filer.FilerEventListener;
import com.alexvagin.filer.FilerException;
import com.alexvagin.filer.OperationResult;
import com.alexvagin.filer.OperationStatus;
import com.alexvagin.filer.OperationType;
import com.alexvagin.filer.SymlinkPolicy;
import com.alexvagin.filer.checkers.CheckResult;
import com.alexvagin.filer.checkers.FileChecker;
import com.alexvagin.filer.checkers.FileCheckerRegistry;
import com.alexvagin.filer.error.AttributePreservationError;
import com.alexvagin.filer.error.BackpressureRejectedError;
import com.alexvagin.filer.error.BrokenSymlinkError;
import com.alexvagin.filer.error.CheckerExecutionError;
import com.alexvagin.filer.error.CorruptedFileError;
import com.alexvagin.filer.error.CustomFileError;
import com.alexvagin.filer.error.EmptySourceFileError;
import com.alexvagin.filer.error.FileError;
import com.alexvagin.filer.error.FileTransferError;
import com.alexvagin.filer.error.HandlerExecutionError;
import com.alexvagin.filer.error.InsufficientDiskSpaceError;
import com.alexvagin.filer.error.NullArgumentError;
import com.alexvagin.filer.error.PostCopyVerificationError;
import com.alexvagin.filer.error.SameFileError;
import com.alexvagin.filer.error.SourceDeleteAfterMoveError;
import com.alexvagin.filer.error.SourceDeleteError;
import com.alexvagin.filer.error.SourceModifiedDuringTransferError;
import com.alexvagin.filer.error.SourceNotFoundError;
import com.alexvagin.filer.error.SourceNotRegularFileError;
import com.alexvagin.filer.error.SourceReadOnlyError;
import com.alexvagin.filer.error.SourceTooLargeError;
import com.alexvagin.filer.error.SymlinkError;
import com.alexvagin.filer.error.TargetAlreadyExistsError;
import com.alexvagin.filer.error.TargetDirectoryMissingError;
import com.alexvagin.filer.error.TargetIsDirectoryError;
import com.alexvagin.filer.error.TargetNotWritableError;
import com.alexvagin.filer.error.TargetReadOnlyError;
import com.alexvagin.filer.error.UnsupportedExtensionError;
import com.alexvagin.filer.handler.ErrorContext;
import com.alexvagin.filer.handler.ErrorHandlerRegistry;
import com.alexvagin.filer.handler.Resolution;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.CopyOption;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * EN: Executes the complete 5-stage single-file copy/move pipeline on a virtual thread while performing
 * actual data transfer and byte comparisons asynchronously via {@link AsyncFileTransfer}.
 * <p>
 * RU: Выполняет полный 5-этапный пайплайн копирования/перемещения одного файла в виртуальном потоке,
 * используя асинхронный перенос и побайтовое сравнение через {@link AsyncFileTransfer}.
 */
public final class FileOperationPipeline {

    private static final Logger LOG = LoggerFactory.getLogger(FileOperationPipeline.class);

    public enum TargetMode {
        AUTO,
        TO_DIRECTORY,
        TO_FILE
    }

    public record Config(
            Path sourceBaseDir,
            Path destinationBaseDir,
            BufferSizePolicy bufferSizePolicy,
            long maxFileSize,
            boolean allowEmptyFiles,
            boolean checkContent,
            boolean verifyAfterCopy,
            boolean preserveAttributes,
            long diskSpaceReserveBytes,
            int maxRetries,
            int maxRedirects,
            boolean strictWindowsPathLength,
            SymlinkPolicy symlinkPolicy,
            boolean failExceptionally,
            Predicate<Path> deletePredicate,
            Predicate<Path> skipPredicate,
            FileCheckerRegistry checkerRegistry,
            ErrorHandlerRegistry errorHandlerRegistry,
            FilerEventListener eventListener
    ) {
    }

    // Resolution capability sets per stage / Наборы допустимых решений для каждого типа шага
    private static final Set<Class<? extends Resolution>> TERMINAL_ONLY =
            Set.of(Resolution.Skip.class, Resolution.Fail.class);
    private static final Set<Class<? extends Resolution>> RETRY_OR_TERMINAL =
            Set.of(Resolution.Retry.class, Resolution.RetryAfter.class, Resolution.Skip.class, Resolution.Fail.class);
    private static final Set<Class<? extends Resolution>> SOURCE_VALIDATION_RES =
            Set.of(Resolution.Proceed.class, Resolution.DeleteSource.class, Resolution.Quarantine.class,
                    Resolution.Retry.class, Resolution.RetryAfter.class, Resolution.Skip.class, Resolution.Fail.class);
    private static final Set<Class<? extends Resolution>> SOURCE_RO_RES =
            Set.of(Resolution.Retry.class, Resolution.RetryAfter.class, Resolution.DegradeToCopy.class,
                    Resolution.Proceed.class, Resolution.Skip.class, Resolution.Fail.class);
    private static final Set<Class<? extends Resolution>> TARGET_PATH_RES =
            Set.of(Resolution.RedirectTarget.class, Resolution.Retry.class, Resolution.RetryAfter.class,
                    Resolution.Skip.class, Resolution.Fail.class);
    private static final Set<Class<? extends Resolution>> TARGET_EXISTS_RES =
            Set.of(Resolution.Overwrite.class, Resolution.RedirectTarget.class, Resolution.DeleteSource.class,
                    Resolution.Quarantine.class, Resolution.Skip.class, Resolution.Fail.class);
    private static final Set<Class<? extends Resolution>> DISK_SPACE_RES =
            Set.of(Resolution.Retry.class, Resolution.RetryAfter.class, Resolution.RedirectTarget.class,
                    Resolution.Proceed.class, Resolution.Skip.class, Resolution.Fail.class);
    private static final Set<Class<? extends Resolution>> TRANSFER_RES =
            Set.of(Resolution.Retry.class, Resolution.RetryAfter.class, Resolution.RedirectTarget.class,
                    Resolution.Overwrite.class, Resolution.Proceed.class, Resolution.Skip.class, Resolution.Fail.class);
    private static final Set<Class<? extends Resolution>> DELETE_AFTER_MOVE_RES =
            Set.of(Resolution.Retry.class, Resolution.RetryAfter.class, Resolution.RollbackTarget.class,
                    Resolution.KeepCopy.class, Resolution.Fail.class);
    private static final Set<Class<? extends Resolution>> ATTR_RES =
            Set.of(Resolution.Proceed.class, Resolution.Retry.class, Resolution.RetryAfter.class,
                    Resolution.Skip.class, Resolution.Fail.class);

    private final Config config;
    private final AsyncConcurrencyGate gate;

    public FileOperationPipeline(Config config, AsyncConcurrencyGate gate) {
        this.config = config;
        this.gate = gate;
    }

    /**
     * EN: Handles a backpressure rejection through the standard error handler registry and listener.
     * RU: Обрабатывает отказ backpressure через стандартный реестр обработчиков и слушатель событий.
     */
    public CompletableFuture<OperationResult> handleBackpressureRejection(
            OperationType operationType,
            Path rawSource,
            Path rawDestination,
            int maxConcurrency,
            int maxPending
    ) {
        Instant started = Instant.now();
        List<ErrorEvent> events = new ArrayList<>();
        Path resolvedSource = resolveWithBase(rawSource, config.sourceBaseDir());
        Path resolvedDest = resolveWithBase(rawDestination, config.destinationBaseDir());
        BackpressureRejectedError error = new BackpressureRejectedError(
                resolvedSource, resolvedDest, maxConcurrency, maxPending,
                "Backpressure queue is full (maxConcurrency=" + maxConcurrency + ", maxPending=" + maxPending + ")");
        RunState state = new RunState(operationType, resolvedSource, resolvedDest, resolvedDest,
                started, events, new AtomicBoolean(false));
        Resolution res = dispatchError(state, error, 1, TERMINAL_ONLY);
        OperationResult result = finishFromTerminalResolution(state, error, res);
        return wrapResult(result);
    }

    /**
     * EN: Runs the full single-file pipeline and returns a completed future with {@link OperationResult}.
     * RU: Запускает полный пайплайн для одного файла и возвращает future с {@link OperationResult}.
     */
    public CompletableFuture<OperationResult> execute(
            OperationType initialType,
            Path rawSource,
            Path rawDestination,
            TargetMode targetMode,
            AtomicBoolean cancelled
    ) {
        Instant started = Instant.now();
        List<ErrorEvent> events = new ArrayList<>();
        RunState state = new RunState(initialType, rawSource, rawDestination, rawDestination, started, events, cancelled);

        try {
            config.eventListener().onStart(initialType, rawSource, rawDestination);
            OperationResult result = runStages(state, rawSource, rawDestination, targetMode);
            config.eventListener().onComplete(result);
            return wrapResult(result);
        } catch (CancellationException e) {
            OperationResult res = state.buildResult(OperationStatus.CANCELLED, null, e);
            config.eventListener().onComplete(res);
            return CompletableFuture.completedFuture(res);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            OperationResult res = state.buildResult(OperationStatus.CANCELLED, null, e);
            config.eventListener().onComplete(res);
            return CompletableFuture.completedFuture(res);
        }
    }

    private OperationResult runStages(
            RunState state,
            Path rawSource,
            Path rawDestination,
            TargetMode targetMode
    ) throws InterruptedException {
        checkCancelled(state);

        // ==================== Stage 1: Arguments, Base Dirs & Source Existence ====================
        if (rawSource == null) {
            NullArgumentError err = new NullArgumentError(null, rawDestination, "source", "source path must not be null");
            return finishFromTerminalResolution(state, err, dispatchError(state, err, 1, TERMINAL_ONLY));
        }
        if (rawDestination == null) {
            NullArgumentError err = new NullArgumentError(rawSource, null, "destination", "destination path must not be null");
            return finishFromTerminalResolution(state, err, dispatchError(state, err, 1, TERMINAL_ONLY));
        }

        state.source = resolveWithBase(rawSource, config.sourceBaseDir());
        Path resolvedDest = resolveWithBase(rawDestination, config.destinationBaseDir());
        state.originalDestination = resolvedDest;
        state.target = computeInitialTarget(state.source, resolvedDest, targetMode);

        // Source existence (NOFOLLOW_LINKS)
        for (int attempt = 1; ; attempt++) {
            checkCancelled(state);
            if (Files.exists(state.source, LinkOption.NOFOLLOW_LINKS)) {
                break;
            }
            SourceNotFoundError err = new SourceNotFoundError(
                    state.source, state.target, "Source file does not exist: " + state.source);
            Resolution res = dispatchError(state, err, attempt, RETRY_OR_TERMINAL);
            if (isRetry(res)) {
                waitIfDelayed(res, state);
                continue;
            }
            return finishFromTerminalResolution(state, err, res);
        }

        // Symlink check
        if (Files.isSymbolicLink(state.source)) {
            Path linkTarget = readLinkQuietly(state.source);
            if (!Files.exists(state.source)) {
                // EN: Broken symlink (link exists, target does not). / RU: Битый симлинк (ссылка есть, цели нет).
                for (int attempt = 1; ; attempt++) {
                    checkCancelled(state);
                    BrokenSymlinkError err = new BrokenSymlinkError(
                            state.source, state.target, linkTarget,
                            "Source is a broken symbolic link: " + state.source + " -> " + linkTarget);
                    Resolution res = dispatchError(state, err, attempt,
                            Set.of(Resolution.DeleteSource.class, Resolution.Retry.class, Resolution.RetryAfter.class,
                                    Resolution.Skip.class, Resolution.Fail.class));
                    if (isRetry(res)) {
                        waitIfDelayed(res, state);
                        if (Files.exists(state.source)) {
                            break;
                        }
                        continue;
                    }
                    if (res instanceof Resolution.DeleteSource) {
                        return performSourceDeletion(state, false);
                    }
                    return finishFromTerminalResolution(state, err, res);
                }
            } else if (config.symlinkPolicy() == SymlinkPolicy.SKIP) {
                return state.buildResult(OperationStatus.SKIPPED, null, null);
            } else if (config.symlinkPolicy() == SymlinkPolicy.ERROR) {
                SymlinkError err = new SymlinkError(
                        state.source, state.target, linkTarget,
                        "Source is a symbolic link and SymlinkPolicy.ERROR is active: " + state.source);
                Resolution res = dispatchError(state, err, 1,
                        Set.of(Resolution.Proceed.class, Resolution.DeleteSource.class,
                                Resolution.Skip.class, Resolution.Fail.class));
                if (res instanceof Resolution.DeleteSource) {
                    return performSourceDeletion(state, false);
                }
                if (!(res instanceof Resolution.Proceed)) {
                    return finishFromTerminalResolution(state, err, res);
                }
            }
        }

        // Regular file check
        if (!Files.isRegularFile(state.source)) {
            SourceNotRegularFileError err = new SourceNotRegularFileError(
                    state.source, state.target, "Source is not a regular file: " + state.source);
            return finishFromTerminalResolution(state, err, dispatchError(state, err, 1, TERMINAL_ONLY));
        }

        // Same-file check (after verifying source exists!)
        if (state.target != null && isSameFileNotCaseRename(state.source, state.target, state.operationType)) {
            SameFileError err = new SameFileError(
                    state.source, state.target, "Source and target refer to the same file: " + state.source);
            Resolution res = dispatchError(state, err, 1,
                    Set.of(Resolution.RedirectTarget.class, Resolution.Skip.class, Resolution.Fail.class));
            if (res instanceof Resolution.RedirectTarget(Path newTarget)) {
                state.redirectCount++;
                state.target = newTarget;
            } else {
                return finishFromTerminalResolution(state, err, res);
            }
        }

        // ==================== Stage 2: Source Filters & Pre-Flight Checks ====================
        if (config.deletePredicate() != null && config.deletePredicate().test(state.source)) {
            return performSourceDeletion(state, true);
        }
        if (config.skipPredicate() != null && config.skipPredicate().test(state.source)) {
            return state.buildResult(OperationStatus.SKIPPED, null, null);
        }

        // Source readability / lock check + initial metadata snapshot
        BasicFileAttributes initialAttrs;
        for (int attempt = 1; ; attempt++) {
            checkCancelled(state);
            try {
                try (FileChannel ignored = FileChannel.open(state.source, StandardOpenOption.READ)) {
                    initialAttrs = Files.readAttributes(state.source, BasicFileAttributes.class);
                }
                break;
            } catch (IOException e) {
                FileError err = IoErrorClassifier.classifySourceAccessError(state.source, state.target, e);
                Resolution res = dispatchError(state, err, attempt, RETRY_OR_TERMINAL);
                if (isRetry(res)) {
                    waitIfDelayed(res, state);
                    continue;
                }
                return finishFromTerminalResolution(state, err, res);
            }
        }

        long sourceSize = initialAttrs.size();
        Instant initialLastModified = initialAttrs.lastModifiedTime().toInstant();

        // Empty file check
        if (!config.allowEmptyFiles() && sourceSize == 0L) {
            EmptySourceFileError err = new EmptySourceFileError(
                    state.source, state.target, "Source file is empty (0 bytes): " + state.source);
            Resolution res = dispatchError(state, err, 1, SOURCE_VALIDATION_RES);
            OperationResult alt = handleValidationOutcome(state, err, res);
            if (alt != null) {
                return alt;
            }
        }

        // Max file size check
        if (sourceSize > config.maxFileSize()) {
            SourceTooLargeError err = new SourceTooLargeError(
                    state.source, state.target, sourceSize, config.maxFileSize(),
                    "Source file size (" + sourceSize + " bytes) exceeds limit (" + config.maxFileSize() + " bytes)");
            Resolution res = dispatchError(state, err, 1, SOURCE_VALIDATION_RES);
            OperationResult alt = handleValidationOutcome(state, err, res);
            if (alt != null) {
                return alt;
            }
        }

        // Read-only source check for MOVE
        if (state.operationType == OperationType.MOVE) {
            for (int attempt = 1; ; attempt++) {
                checkCancelled(state);
                if (!IoErrorClassifier.isReadOnly(state.source)) {
                    break;
                }
                SourceReadOnlyError err = new SourceReadOnlyError(
                        state.source, state.target, "Source file is read-only during MOVE: " + state.source, null);
                Resolution res = dispatchError(state, err, attempt, SOURCE_RO_RES);
                if (isRetry(res)) {
                    waitIfDelayed(res, state);
                    continue;
                }
                if (res instanceof Resolution.DegradeToCopy) {
                    state.operationType = OperationType.COPY;
                    break;
                }
                if (res instanceof Resolution.Proceed) {
                    break;
                }
                return finishFromTerminalResolution(state, err, res);
            }
        }

        // ==================== Stage 3: Content Validation (FileChecker) ====================
        if (config.checkContent()) {
            OperationResult validationOutcome = runContentValidation(state);
            if (validationOutcome != null) {
                return validationOutcome;
            }
        }

        // ==================== Stages 4 & 5: Target Validation, Transfer & Commit ====================
        // EN: Outer loop supports target redirects (e.g. renameWithNumericSuffix, redirectTo fallbackDir).
        // RU: Внешний цикл поддерживает перенаправление цели (renameWithNumericSuffix, redirectTo fallbackDir).
        boolean allowOverwrite = false;

        targetLoop:
        while (true) {
            checkCancelled(state);

            // Stage 4.0: Target filename / path length constraints
            FileError pathConstraintErr = IoErrorClassifier.validateTargetPath(
                    state.source, state.target, config.strictWindowsPathLength());
            if (pathConstraintErr != null) {
                Resolution res = dispatchError(state, pathConstraintErr, 1, TARGET_PATH_RES);
                if (res instanceof Resolution.RedirectTarget(Path newTarget)) {
                    if (state.redirectCount >= config.maxRedirects()) {
                        return finishRedirectExhausted(state, pathConstraintErr);
                    }
                    state.redirectCount++;
                    state.target = newTarget;
                    allowOverwrite = false;
                    continue targetLoop;
                }
                return finishFromTerminalResolution(state, pathConstraintErr, res);
            }

            // Re-check SameFile after redirect
            if (isSameFileNotCaseRename(state.source, state.target, state.operationType)) {
                SameFileError err = new SameFileError(
                        state.source, state.target, "Redirected target resolves to source file: " + state.target);
                Resolution res = dispatchError(state, err, 1,
                        Set.of(Resolution.RedirectTarget.class, Resolution.Skip.class, Resolution.Fail.class));
                if (res instanceof Resolution.RedirectTarget(Path newTarget)) {
                    if (state.redirectCount >= config.maxRedirects()) {
                        return finishRedirectExhausted(state, err);
                    }
                    state.redirectCount++;
                    state.target = newTarget;
                    allowOverwrite = false;
                    continue targetLoop;
                }
                return finishFromTerminalResolution(state, err, res);
            }

            // Stage 4.1: Target parent directory exists
            Path targetParent = state.target.toAbsolutePath().normalize().getParent();
            if (targetParent != null) {
                for (int attempt = 1; ; attempt++) {
                    checkCancelled(state);
                    if (Files.exists(targetParent) && Files.isDirectory(targetParent)) {
                        break;
                    }
                    TargetDirectoryMissingError err = new TargetDirectoryMissingError(
                            state.source, state.target, targetParent,
                            "Target parent directory does not exist: " + targetParent);
                    Resolution res = dispatchError(state, err, attempt, TARGET_PATH_RES);
                    if (isRetry(res)) {
                        waitIfDelayed(res, state);
                        continue;
                    }
                    if (res instanceof Resolution.RedirectTarget(Path newTarget)) {
                        if (state.redirectCount >= config.maxRedirects()) {
                            return finishRedirectExhausted(state, err);
                        }
                        state.redirectCount++;
                        state.target = newTarget;
                        allowOverwrite = false;
                        continue targetLoop;
                    }
                    return finishFromTerminalResolution(state, err, res);
                }

                // Stage 4.2: Target parent directory writable
                for (int attempt = 1; ; attempt++) {
                    checkCancelled(state);
                    if (Files.isWritable(targetParent)) {
                        break;
                    }
                    TargetNotWritableError err = new TargetNotWritableError(
                            state.source, state.target, targetParent,
                            "Target directory is not writable: " + targetParent, null);
                    Resolution res = dispatchError(state, err, attempt, TARGET_PATH_RES);
                    if (isRetry(res)) {
                        waitIfDelayed(res, state);
                        continue;
                    }
                    if (res instanceof Resolution.RedirectTarget(Path newTarget)) {
                        if (state.redirectCount >= config.maxRedirects()) {
                            return finishRedirectExhausted(state, err);
                        }
                        state.redirectCount++;
                        state.target = newTarget;
                        allowOverwrite = false;
                        continue targetLoop;
                    }
                    return finishFromTerminalResolution(state, err, res);
                }
            }

            // Stage 4.3: Target exists as a directory
            if (Files.exists(state.target, LinkOption.NOFOLLOW_LINKS) && Files.isDirectory(state.target)) {
                TargetIsDirectoryError err = new TargetIsDirectoryError(
                        state.source, state.target, "Target path already exists as a directory: " + state.target);
                Resolution res = dispatchError(state, err, 1,
                        Set.of(Resolution.RedirectTarget.class, Resolution.Skip.class, Resolution.Fail.class));
                if (res instanceof Resolution.RedirectTarget(Path newTarget)) {
                    if (state.redirectCount >= config.maxRedirects()) {
                        return finishRedirectExhausted(state, err);
                    }
                    state.redirectCount++;
                    state.target = newTarget;
                    allowOverwrite = false;
                    continue targetLoop;
                }
                return finishFromTerminalResolution(state, err, res);
            }

            // Stage 4.4: Target regular file already exists
            boolean isCaseOnlyRename = isCaseOnlyRename(state.source, state.target, state.operationType);
            if (!allowOverwrite && !isCaseOnlyRename && Files.exists(state.target, LinkOption.NOFOLLOW_LINKS)) {
                TargetAlreadyExistsError err = IoErrorClassifier.buildTargetAlreadyExists(
                        state.source, state.target, sourceSize);
                Resolution res = dispatchError(state, err, 1, TARGET_EXISTS_RES);
                if (res instanceof Resolution.Overwrite) {
                    allowOverwrite = true;
                } else if (res instanceof Resolution.RedirectTarget(Path newTarget)) {
                    if (state.redirectCount >= config.maxRedirects()) {
                        return finishRedirectExhausted(state, err);
                    }
                    state.redirectCount++;
                    state.target = newTarget;
                    allowOverwrite = false;
                    continue targetLoop;
                } else if (res instanceof Resolution.DeleteSource) {
                    return performSourceDeletion(state, false);
                } else if (res instanceof Resolution.Quarantine(Path qTarget)) {
                    return executeQuarantine(state, qTarget, sourceSize);
                } else {
                    return finishFromTerminalResolution(state, err, res);
                }
            }

            // Stage 4.5: If overwriting existing target, check read-only target attribute
            if (allowOverwrite && Files.exists(state.target, LinkOption.NOFOLLOW_LINKS)) {
                for (int attempt = 1; ; attempt++) {
                    checkCancelled(state);
                    if (!IoErrorClassifier.isReadOnly(state.target)) {
                        break;
                    }
                    TargetReadOnlyError err = new TargetReadOnlyError(
                            state.source, state.target, "Existing target file is read-only: " + state.target, null);
                    Resolution res = dispatchError(state, err, attempt, TARGET_PATH_RES);
                    if (isRetry(res)) {
                        waitIfDelayed(res, state);
                        continue;
                    }
                    if (res instanceof Resolution.RedirectTarget(Path newTarget)) {
                        if (state.redirectCount >= config.maxRedirects()) {
                            return finishRedirectExhausted(state, err);
                        }
                        state.redirectCount++;
                        state.target = newTarget;
                        allowOverwrite = false;
                        continue targetLoop;
                    }
                    return finishFromTerminalResolution(state, err, res);
                }
            }

            // ==================== Stage 5: Transfer & Commit ====================
            boolean sameFsMove = state.operationType == OperationType.MOVE
                    && targetParent != null
                    && isSameFileStore(state.source, targetParent);

            if (sameFsMove) {
                for (int attempt = 1; ; attempt++) {
                    checkCancelled(state);
                    try {
                        moveWithinFileStore(state.source, state.target, allowOverwrite || isCaseOnlyRename);
                        return state.buildResult(OperationStatus.MOVED, null, null);
                    } catch (IOException e) {
                        FileError err = IoErrorClassifier.classifyTransferError(
                                state.source, state.target, sourceSize, e);
                        Resolution res = dispatchError(state, err, attempt, TRANSFER_RES);
                        if (isRetry(res)) {
                            waitIfDelayed(res, state);
                            continue;
                        }
                        if (res instanceof Resolution.Overwrite) {
                            allowOverwrite = true;
                            continue;
                        }
                        if (res instanceof Resolution.RedirectTarget(Path newTarget)) {
                            if (state.redirectCount >= config.maxRedirects()) {
                                return finishRedirectExhausted(state, err);
                            }
                            state.redirectCount++;
                            state.target = newTarget;
                            allowOverwrite = false;
                            continue targetLoop;
                        }
                        return finishFromTerminalResolution(state, err, res);
                    }
                }
            }

            // Cross-FS MOVE or COPY path:
            // Stage 5.1: Disk space check (temp file coexists with target during overwrite, so full sourceSize is needed)
            if (targetParent != null) {
                long requiredBytes = safeAdd(sourceSize, config.diskSpaceReserveBytes());
                for (int attempt = 1; ; attempt++) {
                    checkCancelled(state);
                    long usableSpace = queryUsableSpace(targetParent);
                    if (usableSpace < 0L || usableSpace >= requiredBytes) {
                        break;
                    }
                    InsufficientDiskSpaceError err = new InsufficientDiskSpaceError(
                            state.source, state.target, requiredBytes, usableSpace,
                            "Insufficient disk space on " + targetParent + " (required=" + requiredBytes
                                    + ", available=" + usableSpace + ")",
                            null);
                    Resolution res = dispatchError(state, err, attempt, DISK_SPACE_RES);
                    if (isRetry(res)) {
                        waitIfDelayed(res, state);
                        continue;
                    }
                    if (res instanceof Resolution.RedirectTarget(Path newTarget)) {
                        if (state.redirectCount >= config.maxRedirects()) {
                            return finishRedirectExhausted(state, err);
                        }
                        state.redirectCount++;
                        state.target = newTarget;
                        allowOverwrite = false;
                        continue targetLoop;
                    }
                    if (res instanceof Resolution.Proceed) {
                        break;
                    }
                    return finishFromTerminalResolution(state, err, res);
                }
            }

            // Stage 5.2 - 5.5: Async copy to temp file -> modification check -> byte verify -> attributes -> atomic rename
            int bufferSize = config.bufferSizePolicy().resolveBufferSize(state.source, targetParent, sourceSize);
            for (int attempt = 1; ; attempt++) {
                checkCancelled(state);
                Path tempFile = null;
                try {
                    tempFile = Files.createTempFile(targetParent, ".filer-", ".tmp");
                    awaitAsync(AsyncFileTransfer.copyAsync(
                            state.source, tempFile, bufferSize, state.cancelled, gate.channelIoExecutor()));

                    // Check source was not modified mid-copy
                    BasicFileAttributes afterAttrs = Files.readAttributes(state.source, BasicFileAttributes.class);
                    long currentSize = afterAttrs.size();
                    Instant currentMod = afterAttrs.lastModifiedTime().toInstant();
                    if (currentSize != sourceSize || !currentMod.equals(initialLastModified)) {
                        deleteQuietly(tempFile);
                        tempFile = null;
                        SourceModifiedDuringTransferError err = new SourceModifiedDuringTransferError(
                                state.source, state.target, sourceSize, currentSize, initialLastModified, currentMod,
                                "Source file changed during transfer: " + state.source);
                        Resolution res = dispatchError(state, err, attempt,
                                Set.of(Resolution.Retry.class, Resolution.RetryAfter.class, Resolution.Proceed.class,
                                        Resolution.Skip.class, Resolution.Fail.class));
                        if (isRetry(res)) {
                            sourceSize = currentSize;
                            initialLastModified = currentMod;
                            waitIfDelayed(res, state);
                            continue;
                        }
                        if (!(res instanceof Resolution.Proceed)) {
                            return finishFromTerminalResolution(state, err, res);
                        }
                        // EN: Proceed requires re-copying cleanly if we already deleted tempFile.
                        // RU: Если Proceed — копируем с обновлённым снимком.
                        sourceSize = currentSize;
                        initialLastModified = currentMod;
                        continue;
                    }

                    // Optional post-copy byte-by-byte verification
                    if (config.verifyAfterCopy()) {
                        long mismatch = awaitAsync(AsyncFileTransfer.findFirstMismatchAsync(
                                state.source, tempFile, bufferSize, state.cancelled, gate.channelIoExecutor()));
                        if (mismatch >= 0L) {
                            deleteQuietly(tempFile);
                            tempFile = null;
                            PostCopyVerificationError err = new PostCopyVerificationError(
                                    state.source, state.target, mismatch,
                                    "Post-copy byte mismatch at offset " + mismatch);
                            Resolution res = dispatchError(state, err, attempt, RETRY_OR_TERMINAL);
                            if (isRetry(res)) {
                                waitIfDelayed(res, state);
                                continue;
                            }
                            return finishFromTerminalResolution(state, err, res);
                        }
                    }

                    // Optional attribute preservation (non-fatal if handler returns Proceed)
                    if (config.preserveAttributes()) {
                        OperationResult attrAbort = preserveFileAttributes(state, tempFile, initialAttrs);
                        if (attrAbort != null) {
                            deleteQuietly(tempFile);
                            return attrAbort;
                        }
                    }

                    // Atomic commit: rename .tmp -> target
                    moveWithinFileStore(tempFile, state.target, allowOverwrite);
                    tempFile = null;
                    break;
                } catch (IOException e) {
                    deleteQuietly(tempFile);
                    FileError err = IoErrorClassifier.classifyTransferError(
                            state.source, state.target, sourceSize, e);
                    Resolution res = dispatchError(state, err, attempt, TRANSFER_RES);
                    if (isRetry(res)) {
                        waitIfDelayed(res, state);
                        continue;
                    }
                    if (res instanceof Resolution.Overwrite) {
                        allowOverwrite = true;
                        continue;
                    }
                    if (res instanceof Resolution.RedirectTarget(Path newTarget)) {
                        if (state.redirectCount >= config.maxRedirects()) {
                            return finishRedirectExhausted(state, err);
                        }
                        state.redirectCount++;
                        state.target = newTarget;
                        allowOverwrite = false;
                        continue targetLoop;
                    }
                    return finishFromTerminalResolution(state, err, res);
                } catch (CancellationException | InterruptedException e) {
                    deleteQuietly(tempFile);
                    throw e;
                }
            }

            // Stage 5.6: COPY finishes here; MOVE deletes original source
            if (state.operationType == OperationType.COPY) {
                return state.buildResult(OperationStatus.COPIED, null, null);
            }

            for (int attempt = 1; ; attempt++) {
                checkCancelled(state);
                try {
                    Files.delete(state.source);
                    return state.buildResult(OperationStatus.MOVED, null, null);
                } catch (IOException e) {
                    SourceDeleteAfterMoveError err = new SourceDeleteAfterMoveError(
                            state.source, state.target,
                            "Target committed, but failed to delete original source: " + e.getMessage(), e);
                    Resolution res = dispatchError(state, err, attempt, DELETE_AFTER_MOVE_RES);
                    if (isRetry(res)) {
                        waitIfDelayed(res, state);
                        continue;
                    }
                    if (res instanceof Resolution.RollbackTarget) {
                        deleteQuietly(state.target);
                        return state.buildResult(OperationStatus.ROLLED_BACK, err, e);
                    }
                    if (res instanceof Resolution.KeepCopy) {
                        return state.buildResult(OperationStatus.COPIED_SOURCE_RETAINED, err, e);
                    }
                    return finishFromTerminalResolution(state, err, res);
                }
            }
        }
    }

    private OperationResult runContentValidation(RunState state) throws InterruptedException {
        var maybeChecker = config.checkerRegistry().findFor(state.source);
        if (maybeChecker.isEmpty()) {
            String ext = FileChecker.getFileExtension(state.source);
            UnsupportedExtensionError err = new UnsupportedExtensionError(
                    state.source, state.target, ext,
                    "No FileChecker registered for extension '" + ext + "'");
            Resolution res = dispatchError(state, err, 1, SOURCE_VALIDATION_RES);
            return handleValidationOutcome(state, err, res);
        }
        FileChecker checker = maybeChecker.get();
        for (int attempt = 1; ; attempt++) {
            checkCancelled(state);
            CheckResult checkResult;
            try {
                checkResult = checker.check(state.source);
            } catch (RuntimeException ex) {
                if (ex instanceof CustomFileError customErr) {
                    Resolution res = dispatchError(state, customErr, attempt, SOURCE_VALIDATION_RES);
                    if (isRetry(res)) {
                        waitIfDelayed(res, state);
                        continue;
                    }
                    return handleValidationOutcome(state, customErr, res);
                }
                checkResult = CheckResult.executionError(checker.name(),
                        "Checker threw exception: " + ex.getMessage(), ex);
            }
            if (checkResult.isValid()) {
                return null;
            }
            if (checkResult.isExecutionError()) {
                CheckerExecutionError err = new CheckerExecutionError(
                        state.source, state.target, checkResult.checkerName(),
                        checkResult.message(), checkResult.cause());
                Resolution res = dispatchError(state, err, attempt,
                        Set.of(Resolution.Retry.class, Resolution.RetryAfter.class, Resolution.Proceed.class,
                                Resolution.Skip.class, Resolution.Fail.class));
                if (isRetry(res)) {
                    waitIfDelayed(res, state);
                    continue;
                }
                if (res instanceof Resolution.Proceed) {
                    return null;
                }
                return finishFromTerminalResolution(state, err, res);
            }
            CorruptedFileError err = new CorruptedFileError(
                    state.source, state.target, checkResult.checkerName(),
                    checkResult.message(), checkResult.cause());
            Resolution res = dispatchError(state, err, attempt, SOURCE_VALIDATION_RES);
            if (isRetry(res)) {
                waitIfDelayed(res, state);
                continue;
            }
            return handleValidationOutcome(state, err, res);
        }
    }

    private OperationResult handleValidationOutcome(RunState state, FileError err, Resolution res)
            throws InterruptedException {
        if (res instanceof Resolution.Proceed) {
            return null;
        }
        if (res instanceof Resolution.DeleteSource) {
            return performSourceDeletion(state, false);
        }
        if (res instanceof Resolution.Quarantine(Path qTarget)) {
            long size = querySizeQuietly(state.source);
            return executeQuarantine(state, qTarget, size);
        }
        return finishFromTerminalResolution(state, err, res);
    }

    private OperationResult performSourceDeletion(RunState state, boolean fromPattern) throws InterruptedException {
        for (int attempt = 1; ; attempt++) {
            checkCancelled(state);
            try {
                Files.deleteIfExists(state.source);
                return state.buildResult(OperationStatus.DELETED, null, null);
            } catch (IOException e) {
                SourceDeleteError err = new SourceDeleteError(
                        state.source, state.target,
                        (fromPattern ? "Failed to delete file matching delete pattern: " : "Failed to delete source file: ")
                                + e.getMessage(),
                        e);
                Resolution res = dispatchError(state, err, attempt, RETRY_OR_TERMINAL);
                if (isRetry(res)) {
                    waitIfDelayed(res, state);
                    continue;
                }
                return finishFromTerminalResolution(state, err, res);
            }
        }
    }

    private OperationResult executeQuarantine(RunState state, Path requestedQuarantinePath, long sourceSize)
            throws InterruptedException {
        checkCancelled(state);
        Path parent = requestedQuarantinePath.toAbsolutePath().normalize().getParent();
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path finalTarget = ensureUniquePath(requestedQuarantinePath);
            if (parent != null && isSameFileStore(state.source, parent)) {
                moveWithinFileStore(state.source, finalTarget, false);
            } else {
                int bufSize = config.bufferSizePolicy().resolveBufferSize(state.source, parent, sourceSize);
                Path tmp = Files.createTempFile(parent, ".filer-q-", ".tmp");
                try {
                    awaitAsync(AsyncFileTransfer.copyAsync(
                            state.source, tmp, bufSize, state.cancelled, gate.channelIoExecutor()));
                    moveWithinFileStore(tmp, finalTarget, false);
                } catch (IOException | CancellationException | InterruptedException ex) {
                    deleteQuietly(tmp);
                    throw ex;
                }
                Files.deleteIfExists(state.source);
            }
            state.target = finalTarget;
            return state.buildResult(OperationStatus.QUARANTINED, null, null);
        } catch (IOException e) {
            FileTransferError err = new FileTransferError(
                    state.source, requestedQuarantinePath,
                    "Failed to move file to quarantine: " + e.getMessage(), e);
            return state.buildResult(OperationStatus.FAILED, err, e);
        }
    }

    private OperationResult preserveFileAttributes(
            RunState state,
            Path tempFile,
            BasicFileAttributes sourceAttrs
    ) throws InterruptedException {
        for (int attempt = 1; ; attempt++) {
            checkCancelled(state);
            try {
                Files.setLastModifiedTime(tempFile, sourceAttrs.lastModifiedTime());
                try {
                    PosixFileAttributes posix = Files.readAttributes(state.source, PosixFileAttributes.class);
                    Files.setPosixFilePermissions(tempFile, posix.permissions());
                } catch (UnsupportedOperationException ignored) {
                    // Non-POSIX FS
                }
                try {
                    DosFileAttributes dos = Files.readAttributes(state.source, DosFileAttributes.class);
                    Files.setAttribute(tempFile, "dos:hidden", dos.isHidden());
                    Files.setAttribute(tempFile, "dos:archive", dos.isArchive());
                    Files.setAttribute(tempFile, "dos:system", dos.isSystem());
                } catch (UnsupportedOperationException ignored) {
                    // Non-DOS FS
                }
                return null;
            } catch (IOException e) {
                AttributePreservationError err = new AttributePreservationError(
                        state.source, state.target, "Failed to preserve file attributes: " + e.getMessage(), e);
                Resolution res = dispatchError(state, err, attempt, ATTR_RES);
                if (isRetry(res)) {
                    waitIfDelayed(res, state);
                    continue;
                }
                if (res instanceof Resolution.Proceed) {
                    return null;
                }
                return finishFromTerminalResolution(state, err, res);
            }
        }
    }

    private Resolution dispatchError(
            RunState state,
            FileError error,
            int attempt,
            Set<Class<? extends Resolution>> allowed
    ) {
        ErrorContext ctx = createErrorContext(state, attempt);
        Resolution chosen;
        try {
            chosen = config.errorHandlerRegistry().resolve(error, ctx);
        } catch (Exception handlerEx) {
            LOG.error("ErrorHandler threw exception while handling {}", error.getClass().getSimpleName(), handlerEx);
            return handleHandlerExecutionError(state, error, attempt,
                    "Error handler threw exception: " + handlerEx.getMessage(), handlerEx);
        }

        // EN: Enforce retry/redirect caps and allowed resolution contract.
        // RU: Контролируем лимиты повторов/перенаправлений и допустимость решения для данного типа ошибки.
        if (isRetry(chosen) && attempt > config.maxRetries()) {
            chosen = Resolution.fail(error.cause());
        } else if (!allowed.contains(chosen.getClass())) {
            String msg = "Resolution " + chosen.getClass().getSimpleName()
                    + " is not supported for " + error.getClass().getSimpleName();
            LOG.error(msg);
            return handleHandlerExecutionError(state, error, attempt, msg, new IllegalStateException(msg));
        }

        recordEvent(state, error, chosen, attempt);
        return chosen;
    }

    private Resolution handleHandlerExecutionError(
            RunState state,
            FileError originalError,
            int attempt,
            String message,
            Throwable cause
    ) {
        HandlerExecutionError hErr = new HandlerExecutionError(
                state.source, state.target, originalError, message, cause);
        if (originalError instanceof HandlerExecutionError) {
            recordEvent(state, hErr, Resolution.fail(cause), attempt);
            return Resolution.fail(cause);
        }
        try {
            Resolution res = config.errorHandlerRegistry().resolve(hErr, createErrorContext(state, attempt));
            if (!TERMINAL_ONLY.contains(res.getClass())) {
                res = Resolution.fail(cause);
            }
            recordEvent(state, hErr, res, attempt);
            return res;
        } catch (Exception secondary) {
            Resolution fail = Resolution.fail(cause);
            recordEvent(state, hErr, fail, attempt);
            return fail;
        }
    }

    private void recordEvent(RunState state, FileError error, Resolution resolution, int attempt) {
        state.events.add(new ErrorEvent(error, resolution, attempt, Instant.now()));
        try {
            config.eventListener().onError(error, resolution, attempt);
        } catch (RuntimeException ex) {
            LOG.warn("FilerEventListener.onError threw exception", ex);
        }
    }

    private ErrorContext createErrorContext(RunState state, int attempt) {
        return new ErrorContext(
                state.operationType,
                state.source,
                state.originalDestination,
                state.target,
                attempt,
                config.maxRetries(),
                state.redirectCount,
                config.maxRedirects(),
                state.events,
                (first, second) -> {
                    long sz = querySizeQuietly(first);
                    int bufSize = config.bufferSizePolicy().resolveBufferSize(
                            first, second != null ? second.getParent() : null, sz);
                    try {
                        long mismatch = awaitAsync(AsyncFileTransfer.findFirstMismatchAsync(
                                first, second, bufSize, state.cancelled, gate.channelIoExecutor()));
                        return mismatch == -1L;
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Byte comparison interrupted", ie);
                    }
                }
        );
    }

    private OperationResult finishFromTerminalResolution(RunState state, FileError error, Resolution resolution) {
        if (resolution instanceof Resolution.Skip) {
            return state.buildResult(OperationStatus.SKIPPED, error, null);
        }
        Throwable cause = (resolution instanceof Resolution.Fail(Throwable c) && c != null) ? c : error.cause();
        return state.buildResult(OperationStatus.FAILED, error, cause);
    }

    private OperationResult finishRedirectExhausted(RunState state, FileError error) {
        String msg = "Maximum redirect count (" + config.maxRedirects() + ") exceeded";
        HandlerExecutionError hErr = new HandlerExecutionError(
                state.source, state.target, error, msg, new IllegalStateException(msg));
        recordEvent(state, hErr, Resolution.fail(hErr.cause()), state.redirectCount);
        return state.buildResult(OperationStatus.FAILED, hErr, hErr.cause());
    }

    private CompletableFuture<OperationResult> wrapResult(OperationResult result) {
        if (config.failExceptionally() && result.isFailed()) {
            return CompletableFuture.failedFuture(new FilerException(result));
        }
        return CompletableFuture.completedFuture(result);
    }

    private <T> T awaitAsync(CompletableFuture<T> future) throws IOException, InterruptedException {
        try {
            return future.get();
        } catch (ExecutionException e) {
            Throwable cause = unwrap(e);
            if (cause instanceof IOException io) {
                throw io;
            }
            if (cause instanceof CancellationException ce) {
                throw ce;
            }
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw new IOException(cause);
        }
    }

    private void waitIfDelayed(Resolution resolution, RunState state) throws InterruptedException {
        if (resolution instanceof Resolution.RetryAfter(Duration delay) && !delay.isZero()) {
            CompletableFuture<Void> timer = new CompletableFuture<>();
            var scheduled = gate.delayScheduler().schedule(
                    () -> timer.complete(null), delay.toMillis(), TimeUnit.MILLISECONDS);
            try {
                timer.get();
            } catch (ExecutionException ignored) {
                // Never completes exceptionally
            } finally {
                scheduled.cancel(false);
            }
            checkCancelled(state);
        }
    }

    private static boolean isRetry(Resolution res) {
        return res instanceof Resolution.Retry || res instanceof Resolution.RetryAfter;
    }

    private static void checkCancelled(RunState state) {
        if (state.cancelled.get() || Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Operation cancelled");
        }
    }

    private static Path resolveWithBase(Path path, Path baseDir) {
        if (path == null) {
            return null;
        }
        return baseDir != null ? baseDir.resolve(path) : path;
    }

    private static Path computeInitialTarget(Path source, Path destination, TargetMode mode) {
        Path fileName = source.getFileName();
        return switch (mode) {
            case TO_FILE -> destination;
            case TO_DIRECTORY -> fileName != null ? destination.resolve(fileName) : destination;
            case AUTO -> {
                if (Files.exists(destination) && Files.isDirectory(destination) && fileName != null) {
                    yield destination.resolve(fileName);
                }
                yield destination;
            }
        };
    }

    private static boolean isCaseOnlyRename(Path source, Path target, OperationType opType) {
        if (opType != OperationType.MOVE || source == null || target == null) {
            return false;
        }
        Path srcAbs = source.toAbsolutePath().normalize();
        Path dstAbs = target.toAbsolutePath().normalize();
        if (srcAbs.getParent() == null || !srcAbs.getParent().equals(dstAbs.getParent())) {
            return false;
        }
        String srcName = srcAbs.getFileName().toString();
        String dstName = dstAbs.getFileName().toString();
        return !srcName.equals(dstName) && srcName.equalsIgnoreCase(dstName);
    }

    private static boolean isSameFileNotCaseRename(Path source, Path target, OperationType opType) {
        if (source == null || target == null) {
            return false;
        }
        if (isCaseOnlyRename(source, target, opType)) {
            return false;
        }
        if (source.toAbsolutePath().normalize().equals(target.toAbsolutePath().normalize())) {
            return true;
        }
        try {
            return Files.exists(target, LinkOption.NOFOLLOW_LINKS) && Files.isSameFile(source, target);
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean isSameFileStore(Path source, Path targetDir) {
        try {
            FileStore srcStore = Files.getFileStore(source);
            FileStore dstStore = Files.getFileStore(targetDir);
            return srcStore.equals(dstStore);
        } catch (IOException e) {
            return false;
        }
    }

    private static void moveWithinFileStore(Path source, Path target, boolean replaceExisting) throws IOException {
        CopyOption[] atomicOpts = replaceExisting
                ? new CopyOption[]{StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING}
                : new CopyOption[]{StandardCopyOption.ATOMIC_MOVE};
        try {
            Files.move(source, target, atomicOpts);
        } catch (AtomicMoveNotSupportedException e) {
            CopyOption[] fallbackOpts = replaceExisting
                    ? new CopyOption[]{StandardCopyOption.REPLACE_EXISTING}
                    : new CopyOption[]{};
            Files.move(source, target, fallbackOpts);
        }
    }

    private static Path ensureUniquePath(Path desired) {
        if (!Files.exists(desired)) {
            return desired;
        }
        Path parent = desired.getParent();
        String name = desired.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String stem = (dot > 0 && dot < name.length() - 1) ? name.substring(0, dot) : name;
        String ext = (dot > 0 && dot < name.length() - 1) ? name.substring(dot) : "";
        for (int i = 1; i <= 10_000; i++) {
            Path candidate = parent == null
                    ? Path.of(stem + " (" + i + ")" + ext)
                    : parent.resolve(stem + " (" + i + ")" + ext);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
        return desired;
    }

    private static Path readLinkQuietly(Path symlink) {
        try {
            return Files.readSymbolicLink(symlink);
        } catch (IOException e) {
            return null;
        }
    }

    private static long queryUsableSpace(Path dir) {
        try {
            return Files.getFileStore(dir).getUsableSpace();
        } catch (IOException e) {
            return -1L;
        }
    }

    private static long querySizeQuietly(Path path) {
        try {
            return path != null && Files.exists(path) ? Files.size(path) : 0L;
        } catch (IOException e) {
            return 0L;
        }
    }

    private static long safeAdd(long a, long b) {
        if (b <= 0) {
            return a;
        }
        return Long.MAX_VALUE - a < b ? Long.MAX_VALUE : a + b;
    }

    private static void deleteQuietly(Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ex) {
                LOG.warn("Unable to clean up temporary/rollback file {}", path, ex);
            }
        }
    }

    private static Throwable unwrap(Throwable t) {
        while ((t instanceof ExecutionException || t instanceof CompletionException) && t.getCause() != null) {
            t = t.getCause();
        }
        return t;
    }

    private static final class RunState {
        OperationType operationType;
        Path source;
        Path originalDestination;
        Path target;
        final Instant started;
        final List<ErrorEvent> events;
        final AtomicBoolean cancelled;
        int redirectCount = 0;

        RunState(OperationType operationType, Path source, Path originalDestination, Path target,
                 Instant started, List<ErrorEvent> events, AtomicBoolean cancelled) {
            this.operationType = operationType;
            this.source = source;
            this.originalDestination = originalDestination;
            this.target = target;
            this.started = started;
            this.events = events;
            this.cancelled = cancelled;
        }

        OperationResult buildResult(OperationStatus status, FileError terminalError, Throwable cause) {
            return new OperationResult(
                    status, operationType, source, target, events,
                    Duration.between(started, Instant.now()), terminalError, cause);
        }
    }
}
