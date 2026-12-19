package com.alexvagin.filer;

import com.alexvagin.filer.checkers.CheckResult;
import com.alexvagin.filer.checkers.FileChecker;
import com.alexvagin.filer.checkers.ZipFileChecker;
import com.alexvagin.filer.error.CorruptedFileError;
import com.alexvagin.filer.error.CustomFileError;
import com.alexvagin.filer.error.EmptySourceFileError;
import com.alexvagin.filer.error.FileError;
import com.alexvagin.filer.error.HandlerExecutionError;
import com.alexvagin.filer.error.InsufficientDiskSpaceError;
import com.alexvagin.filer.error.NullArgumentError;
import com.alexvagin.filer.error.SameFileError;
import com.alexvagin.filer.error.SourceNotFoundError;
import com.alexvagin.filer.error.SourceNotRegularFileError;
import com.alexvagin.filer.error.SourceReadOnlyError;
import com.alexvagin.filer.error.SourceTooLargeError;
import com.alexvagin.filer.error.TargetAlreadyExistsError;
import com.alexvagin.filer.error.TargetDirectoryMissingError;
import com.alexvagin.filer.error.TargetError;
import com.alexvagin.filer.error.TargetIsDirectoryError;
import com.alexvagin.filer.error.TargetReadOnlyError;
import com.alexvagin.filer.error.UnsupportedExtensionError;
import com.alexvagin.filer.handler.Handlers;
import com.alexvagin.filer.handler.Resolution;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * EN: Comprehensive tests covering typed {@link FileError} classes, prebuilt {@link Handlers},
 * custom handlers, category fallback, {@link CustomFileError}, and {@link HandlerExecutionError} isolation.
 * <p>
 * RU: Комплексные тесты типизированных классов {@link FileError}, готовых {@link Handlers},
 * кастомных обработчиков, fallback по категориям, {@link CustomFileError} и защиты от падений обработчика.
 */
class FilerErrorHandlingTest {

    @Test
    void nullArgumentsAndSourceNotFoundAndNonRegularFile(@TempDir Path tempDir) throws IOException {
        Path existingDir = Files.createDirectory(tempDir.resolve("dir"));
        Path dst = tempDir.resolve("out.txt");

        try (Filer filer = Filer.builder()
                .onError(NullArgumentError.class, Handlers.logAndFail())
                .onError(SourceNotFoundError.class, Handlers.logAndSkip())
                .onError(SourceNotRegularFileError.class, Handlers.skip())
                .build()) {
            OperationResult nullSrc = filer.copy(null, dst).join();
            assertEquals(OperationStatus.FAILED, nullSrc.status());
            assertInstanceOf(NullArgumentError.class, nullSrc.terminalError());

            OperationResult missing = filer.copy(tempDir.resolve("ghost.txt"), dst).join();
            assertEquals(OperationStatus.SKIPPED, missing.status());
            assertInstanceOf(SourceNotFoundError.class, missing.lastError().orElseThrow());

            OperationResult dirAsSrc = filer.copy(existingDir, dst).join();
            assertEquals(OperationStatus.SKIPPED, dirAsSrc.status());
            assertInstanceOf(SourceNotRegularFileError.class, dirAsSrc.lastError().orElseThrow());
        }
    }

    @Test
    void sameFileErrorCanBeSkipped(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("same.txt");
        Files.writeString(file, "data");

        try (Filer filer = Filer.builder()
                .onError(SameFileError.class, Handlers.skip())
                .build()) {
            OperationResult res = filer.move(file, file).join();
            assertEquals(OperationStatus.SKIPPED, res.status());
            assertTrue(Files.exists(file));
        }
    }

    @Test
    void emptyFileAndTooLargeFileHandledByPrebuiltHandlers(@TempDir Path tempDir) throws IOException {
        Path empty = tempDir.resolve("empty.txt");
        Files.write(empty, new byte[0]);
        Path large = tempDir.resolve("big.bin");
        Files.write(large, new byte[1024]);
        Path outDir = Files.createDirectory(tempDir.resolve("out"));
        Path quarantine = tempDir.resolve("quarantine");

        try (Filer filer = Filer.builder()
                .allowEmptyFiles(false)
                .maxFileSize(512)
                .onError(EmptySourceFileError.class, Handlers.deleteSource())
                .onError(SourceTooLargeError.class, Handlers.moveToQuarantine(quarantine))
                .build()) {
            assertEquals(OperationStatus.DELETED, filer.move(empty, outDir).join().status());
            assertFalse(Files.exists(empty));

            OperationResult bigRes = filer.move(large, outDir).join();
            assertEquals(OperationStatus.QUARANTINED, bigRes.status());
            assertFalse(Files.exists(large));
            assertTrue(Files.exists(quarantine.resolve("big.bin")));
        }
    }

    @Test
    void readOnlySourceClearedAndMovedOrDegradedToCopy(@TempDir Path tempDir) throws IOException {
        Path roFile1 = tempDir.resolve("ro1.txt");
        Path roFile2 = tempDir.resolve("ro2.txt");
        Path outDir = Files.createDirectory(tempDir.resolve("out"));
        Files.writeString(roFile1, "readonly-1");
        Files.writeString(roFile2, "readonly-2");
        markReadOnly(roFile1);
        markReadOnly(roFile2);

        try {
            // Case 1: clearReadOnlyAndRetry removes flag and finishes MOVE
            try (Filer filer = Filer.builder()
                    .onError(SourceReadOnlyError.class, Handlers.clearReadOnlyAndRetry())
                    .build()) {
                OperationResult res = filer.move(roFile1, outDir).join();
                assertEquals(OperationStatus.MOVED, res.status());
                assertFalse(Files.exists(roFile1));
                assertEquals("readonly-1", Files.readString(outDir.resolve("ro1.txt")));
            }

            // Case 2: copyInsteadOfMove degrades MOVE -> COPY and keeps original read-only source
            try (Filer filer = Filer.builder()
                    .onError(SourceReadOnlyError.class, Handlers.copyInsteadOfMove())
                    .build()) {
                OperationResult res = filer.move(roFile2, outDir).join();
                assertEquals(OperationStatus.COPIED, res.status());
                assertTrue(Files.exists(roFile2));
                assertEquals("readonly-2", Files.readString(outDir.resolve("ro2.txt")));
            }
        } finally {
            clearReadOnlyQuietly(roFile1);
            clearReadOnlyQuietly(roFile2);
            clearReadOnlyQuietly(outDir.resolve("ro1.txt"));
            clearReadOnlyQuietly(outDir.resolve("ro2.txt"));
        }
    }

    @Test
    void targetAlreadyExistsDuplicateDeletedAndNonDuplicateRenamed(@TempDir Path tempDir) throws IOException {
        Path outDir = Files.createDirectory(tempDir.resolve("out"));
        Path existing = outDir.resolve("doc.txt");
        Files.writeString(existing, "SAME-CONTENT");

        // Identical duplicate -> deleted by deleteSourceIfDuplicate
        Path dupSrc = tempDir.resolve("dup").resolve("doc.txt");
        Files.createDirectories(dupSrc.getParent());
        Files.writeString(dupSrc, "SAME-CONTENT");

        // Same size, DIFFERENT content -> falls through to renameWithNumericSuffix!
        Path diffSrc = tempDir.resolve("diff").resolve("doc.txt");
        Files.createDirectories(diffSrc.getParent());
        Files.writeString(diffSrc, "DIFF-CONTENT");

        try (Filer filer = Filer.builder()
                .onError(TargetAlreadyExistsError.class,
                        Handlers.deleteSourceIfDuplicate()
                                .orElse(Handlers.renameWithNumericSuffix()))
                .build()) {
            OperationResult dupRes = filer.move(dupSrc, outDir).join();
            assertEquals(OperationStatus.DELETED, dupRes.status());
            assertFalse(Files.exists(dupSrc));
            assertEquals("SAME-CONTENT", Files.readString(existing));

            OperationResult diffRes = filer.move(diffSrc, outDir).join();
            assertEquals(OperationStatus.MOVED, diffRes.status());
            assertEquals(outDir.resolve("doc (1).txt"), diffRes.target());
            assertEquals("DIFF-CONTENT", Files.readString(outDir.resolve("doc (1).txt")));
        }
    }

    @Test
    void overwriteIfNewerAndReadOnlyTargetOverwrite(@TempDir Path tempDir) throws IOException {
        Path src = tempDir.resolve("cfg.txt");
        Path dst = tempDir.resolve("out/cfg.txt");
        Files.createDirectories(dst.getParent());

        Files.writeString(dst, "old-version");
        Files.setLastModifiedTime(dst, FileTime.from(Instant.now().minusSeconds(3600)));
        markReadOnly(dst);

        Files.writeString(src, "new-version");
        Files.setLastModifiedTime(src, FileTime.from(Instant.now()));

        try (Filer filer = Filer.builder()
                .onError(TargetAlreadyExistsError.class, Handlers.overwriteIfNewer().orElse(Handlers.skip()))
                .onError(TargetReadOnlyError.class, Handlers.clearTargetReadOnlyAndRetry())
                .build()) {
            OperationResult res = filer.copyToFile(src, dst).join();
            assertEquals(OperationStatus.COPIED, res.status());
            assertEquals("new-version", Files.readString(dst));
        } finally {
            clearReadOnlyQuietly(dst);
        }
    }

    @Test
    void targetIsDirectoryRedirectsWithNumericSuffix(@TempDir Path tempDir) throws IOException {
        Path src = tempDir.resolve("report");
        Files.writeString(src, "file-payload");
        Path outDir = Files.createDirectory(tempDir.resolve("out"));
        Files.createDirectory(outDir.resolve("report")); // Existing directory blocking target file name

        try (Filer filer = Filer.builder()
                .onError(TargetIsDirectoryError.class, Handlers.renameWithNumericSuffix())
                .build()) {
            OperationResult res = filer.copyToDirectory(src, outDir).join();
            assertEquals(OperationStatus.COPIED, res.status());
            assertEquals(outDir.resolve("report (1)"), res.target());
            assertEquals("file-payload", Files.readString(res.target()));
        }
    }

    @Test
    void insufficientDiskSpaceErrorTriggersCustomHandler(@TempDir Path tempDir) throws IOException {
        Path src = tempDir.resolve("video.bin");
        Path dst = tempDir.resolve("video-copy.bin");
        Files.writeString(src, "payload-bytes");

        AtomicBoolean inspected = new AtomicBoolean(false);
        try (Filer filer = Filer.builder()
                // Force deterministic InsufficientDiskSpaceError via huge reserve requirement
                .diskSpaceReserveBytes(Long.MAX_VALUE / 2)
                .onError(InsufficientDiskSpaceError.class, (err, ctx) -> {
                    assertTrue(err.requiredBytes() > err.availableBytes());
                    inspected.set(true);
                    return Resolution.skip();
                })
                .build()) {
            OperationResult res = filer.copyToFile(src, dst).join();
            assertEquals(OperationStatus.SKIPPED, res.status());
            assertTrue(inspected.get());
        }
    }

    @Test
    void contentValidationQuarantinesCorruptedZipAndAllowsValidZip(@TempDir Path tempDir) throws IOException {
        Path outDir = Files.createDirectory(tempDir.resolve("out"));
        Path quarantine = tempDir.resolve("corrupted");

        Path validZip = tempDir.resolve("good.zip");
        try (var in = getClass().getClassLoader().getResourceAsStream("test.zip")) {
            Files.copy(in, validZip);
        }
        Path badZip = tempDir.resolve("broken.zip");
        Files.writeString(badZip, "not-actually-a-zip");

        Path unknownExt = tempDir.resolve("readme.md");
        Files.writeString(unknownExt, "# hello");

        try (Filer filer = Filer.builder()
                .checkContent(true)
                .registerChecker(new ZipFileChecker())
                .onError(CorruptedFileError.class, Handlers.moveToQuarantine(quarantine))
                .onError(UnsupportedExtensionError.class, Handlers.allowProceed())
                .build()) {
            assertEquals(OperationStatus.MOVED, filer.move(validZip, outDir).join().status());
            assertTrue(Files.exists(outDir.resolve("good.zip")));

            OperationResult badRes = filer.move(badZip, outDir).join();
            assertEquals(OperationStatus.QUARANTINED, badRes.status());
            assertTrue(Files.exists(quarantine.resolve("broken.zip")));

            assertEquals(OperationStatus.MOVED, filer.move(unknownExt, outDir).join().status());
            assertTrue(Files.exists(outDir.resolve("readme.md")));
        }
    }

    @Test
    void customFileErrorAndCategoryFallbackAndEventListenerWorkTogether(@TempDir Path tempDir) throws IOException {
        Path infected = tempDir.resolve("doc.scan");
        Files.writeString(infected, "EICAR-TEST-SIGNATURE");
        Path missingTargetDir = tempDir.resolve("non-existent-parent/doc.scan");

        List<String> observedEvents = new CopyOnWriteArrayList<>();
        FilerEventListener listener = new FilerEventListener() {
            @Override
            public void onError(FileError error, Resolution resolution, int attempt) {
                observedEvents.add(error.getClass().getSimpleName() + "->" + resolution.getClass().getSimpleName());
            }
        };

        FileChecker customAvChecker = new FileChecker(List.of("scan"), 1024 * 1024) {
            @Override
            public CheckResult check(Path path) {
                throw new InfectedFileException(path, null, "Simulated malware detected");
            }
        };

        try (Filer filer = Filer.builder()
                .checkContent(true)
                .registerChecker(customAvChecker)
                .onError(InfectedFileException.class, (err, ctx) -> Resolution.deleteSource())
                // Category-level fallback for any TargetError
                .onError(TargetError.class, Handlers.logAndSkip())
                .listener(listener)
                .build()) {
            OperationResult res1 = filer.move(infected, missingTargetDir).join();
            assertEquals(OperationStatus.DELETED, res1.status());
            assertFalse(Files.exists(infected));

            Path clean = tempDir.resolve("clean.txt");
            Files.writeString(clean, "ok");
            try (Filer filer2 = Filer.builder()
                    .onError(TargetError.class, Handlers.skip())
                    .onError(TargetDirectoryMissingError.class, (e, c) -> Resolution.pass()) // falls through to TargetError!
                    .listener(listener)
                    .build()) {
                OperationResult res2 = filer2.copyToFile(clean, missingTargetDir).join();
                assertEquals(OperationStatus.SKIPPED, res2.status());
            }
        }

        assertTrue(observedEvents.stream().anyMatch(e -> e.startsWith("InfectedFileException->DeleteSource")));
        assertTrue(observedEvents.stream().anyMatch(e -> e.startsWith("TargetDirectoryMissingError->Skip")));
    }

    @Test
    void buggyHandlerThrowingOrReturningUnsupportedResolutionIsSafelyContained(@TempDir Path tempDir) {
        Path missing = tempDir.resolve("missing.txt");
        Path dst = tempDir.resolve("dst.txt");

        // Handler throws RuntimeException -> wrapped into HandlerExecutionError
        try (Filer filer = Filer.builder()
                .onError(SourceNotFoundError.class, (e, ctx) -> {
                    throw new IllegalStateException("bug in user handler");
                })
                .build()) {
            OperationResult res = filer.copy(missing, dst).join();
            assertEquals(OperationStatus.FAILED, res.status());
            assertTrue(res.events().stream().anyMatch(ev -> ev.error() instanceof HandlerExecutionError));
        }

        // Handler returns OVERWRITE on SourceNotFoundError -> rejected as HandlerExecutionError
        try (Filer filer = Filer.builder()
                .onError(SourceNotFoundError.class, (e, ctx) -> Resolution.overwrite())
                .onError(HandlerExecutionError.class, Handlers.logAndSkip())
                .build()) {
            OperationResult res = filer.copy(missing, dst).join();
            assertEquals(OperationStatus.SKIPPED, res.status());
            assertTrue(res.events().stream().anyMatch(ev -> ev.error() instanceof HandlerExecutionError));
        }
    }

    private static final class InfectedFileException extends RuntimeException implements CustomFileError {
        private final Path source;
        private final Path target;

        InfectedFileException(Path source, Path target, String message) {
            super(message);
            this.source = source;
            this.target = target;
        }

        @Override public Path source() { return source; }
        @Override public Path target() { return target; }
        @Override public String message() { return getMessage(); }
        @Override public Throwable cause() { return this; }
    }

    private static void markReadOnly(Path path) throws IOException {
        try {
            Files.setAttribute(path, "dos:readonly", Boolean.TRUE);
            return;
        } catch (UnsupportedOperationException ignored) {
            // Non-Windows
        }
        try {
            Files.setPosixFilePermissions(path, EnumSet.of(PosixFilePermission.OWNER_READ));
            return;
        } catch (UnsupportedOperationException ignored) {
            // Non-POSIX
        }
        path.toFile().setReadOnly();
    }

    private static void clearReadOnlyQuietly(Path path) {
        if (path != null && Files.exists(path)) {
            try {
                Handlers.clearReadOnlyAttribute(path);
            } catch (IOException ignored) {
                // Ignore cleanup
            }
        }
    }
}
