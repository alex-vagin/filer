package com.alexvagin.filer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * EN: Core functional tests for {@link Filer}: defaults, copy/move, base directories, delete/skip patterns,
 * post-copy byte verification, and failExceptionally mode.
 * <p>
 * RU: Базовые функциональные тесты {@link Filer}: дефолтная конфигурация, copy/move, базовые каталоги,
 * паттерны удаления/пропуска, побайтовая верификация и режим failExceptionally.
 */
class FilerCoreTest {

    @Test
    void defaultBuilderProducesFullyFunctionalFiler(@TempDir Path tempDir) throws IOException {
        Path src = tempDir.resolve("hello.txt");
        Path dstDir = Files.createDirectory(tempDir.resolve("out"));
        Files.writeString(src, "Hello Filer!");

        try (Filer filer = Filer.builder().build()) {
            assertEquals(Filer.DEFAULT_MAX_CONCURRENCY, filer.maxConcurrency());
            assertEquals(BackpressureStrategy.BLOCK_CALLER, filer.backpressureStrategy());

            OperationResult copyRes = filer.copy(src, dstDir).join();
            assertEquals(OperationStatus.COPIED, copyRes.status());
            assertTrue(Files.exists(src));
            assertEquals("Hello Filer!", Files.readString(dstDir.resolve("hello.txt")));

            Path movedTarget = tempDir.resolve("moved.txt");
            OperationResult moveRes = filer.move(src, movedTarget).join();
            assertEquals(OperationStatus.MOVED, moveRes.status());
            assertFalse(Files.exists(src));
            assertEquals("Hello Filer!", Files.readString(movedTarget));
        }
    }

    @Test
    void baseDirectoriesResolveRelativePathsAndSupportSingleArgOverload(@TempDir Path tempDir) throws IOException {
        Path srcBase = Files.createDirectories(tempDir.resolve("inbox"));
        Path dstBase = Files.createDirectories(tempDir.resolve("archive"));
        Path nestedSrc = Files.createDirectories(srcBase.resolve("2026")).resolve("note.txt");
        Files.createDirectories(dstBase.resolve("2026"));
        Files.writeString(nestedSrc, "relative-content");

        try (Filer filer = Filer.builder()
                .sourceBaseDir(srcBase)
                .destinationBaseDir(dstBase)
                .build()) {
            OperationResult res = filer.move(Path.of("2026/note.txt")).join();
            assertEquals(OperationStatus.MOVED, res.status());
            assertFalse(Files.exists(nestedSrc));
            assertEquals("relative-content", Files.readString(dstBase.resolve("2026/note.txt")));
        }
    }

    @Test
    void copyToDirectoryTreatsNonExistentDestinationAsDirectory(@TempDir Path tempDir) throws IOException {
        Path src = tempDir.resolve("report.pdf");
        Files.writeString(src, "pdf-bytes");
        Path missingDir = tempDir.resolve("new-folder/nested");

        try (Filer filer = Filer.builder()
                .onError(com.alexvagin.filer.error.TargetDirectoryMissingError.class,
                        com.alexvagin.filer.handler.Handlers.createDirectoriesAndRetry())
                .build()) {
            OperationResult res = filer.copyToDirectory(src, missingDir).join();
            assertEquals(OperationStatus.COPIED, res.status());
            assertEquals(missingDir.resolve("report.pdf"), res.target());
            assertEquals("pdf-bytes", Files.readString(missingDir.resolve("report.pdf")));
        }
    }

    @Test
    void deleteAndSkipPatternsWorkByGlobRegexAndPredicate(@TempDir Path tempDir) throws IOException {
        Path junk = tempDir.resolve("Thumbs.db");
        Path regexJunk = tempDir.resolve("sample_01.mp4");
        Path partial = tempDir.resolve("video.mp4.part");
        Path good = tempDir.resolve("keep.txt");
        Path outDir = Files.createDirectory(tempDir.resolve("out"));

        Files.writeString(junk, "junk");
        Files.writeString(regexJunk, "sample");
        Files.writeString(partial, "downloading");
        Files.writeString(good, "important");

        try (Filer filer = Filer.builder()
                .deleteIfNameMatchesGlob("Thumbs.db", "*.tmp")
                .deleteIfNameMatchesRegex("^sample_.*\\.mp4$")
                .skipIfNameMatchesGlob("*.part")
                .build()) {
            assertEquals(OperationStatus.DELETED, filer.move(junk, outDir).join().status());
            assertFalse(Files.exists(junk));

            assertEquals(OperationStatus.DELETED, filer.move(regexJunk, outDir).join().status());
            assertFalse(Files.exists(regexJunk));

            assertEquals(OperationStatus.SKIPPED, filer.move(partial, outDir).join().status());
            assertTrue(Files.exists(partial));

            assertEquals(OperationStatus.MOVED, filer.move(good, outDir).join().status());
            assertEquals("important", Files.readString(outDir.resolve("keep.txt")));
        }
    }

    @Test
    void asyncCopyWithPostCopyByteVerificationHandlesMultiMegabyteFile(@TempDir Path tempDir) throws IOException {
        Path src = tempDir.resolve("large.bin");
        Path dst = tempDir.resolve("large-copy.bin");
        byte[] payload = new byte[2 * 1024 * 1024 + 137]; // > 2 MiB, non-aligned tail
        new Random(42).nextBytes(payload);
        Files.write(src, payload);

        try (Filer filer = Filer.builder()
                .verifyAfterCopy(true)
                .bufferSizePolicy(BufferSizePolicy.auto())
                .build()) {
            OperationResult res = filer.copyToFile(src, dst).join();
            assertEquals(OperationStatus.COPIED, res.status());
            assertArrayEquals(payload, Files.readAllBytes(dst));
        }
    }

    @Test
    void failExceptionallyCompletesFutureWithFilerException(@TempDir Path tempDir) {
        Path missing = tempDir.resolve("does-not-exist.txt");
        Path target = tempDir.resolve("target.txt");

        try (Filer filer = Filer.builder().failExceptionally(true).build()) {
            CompletionException ex = assertThrows(CompletionException.class,
                    () -> filer.copy(missing, target).join());
            FilerException filerEx = assertInstanceOf(FilerException.class, ex.getCause());
            assertEquals(OperationStatus.FAILED, filerEx.result().status());
        }
    }
}
