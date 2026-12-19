package com.alexvagin.filer;

import com.alexvagin.filer.checkers.CheckResult;
import com.alexvagin.filer.checkers.FileChecker;
import com.alexvagin.filer.error.BackpressureRejectedError;
import com.alexvagin.filer.error.TargetDirectoryMissingError;
import com.alexvagin.filer.handler.Handlers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * EN: Concurrency, backpressure ({@code maxConcurrency}, {@code BLOCK_CALLER}, {@code REJECT}),
 * and caller-driven directory traversal usage examples for {@link Filer}.
 * <p>
 * RU: Тесты параллелизма, backpressure ({@code maxConcurrency}, {@code BLOCK_CALLER}, {@code REJECT})
 * и пример обхода каталога на стороне вызывающего кода с использованием {@link Filer}.
 */
class FilerConcurrencyAndBackpressureTest {

    @Test
    void enforcesMaxConcurrencyLimitUnderBlockCallerBackpressure(@TempDir Path tempDir) throws IOException {
        Path srcDir = Files.createDirectory(tempDir.resolve("src"));
        Path dstDir = Files.createDirectory(tempDir.resolve("dst"));
        int fileCount = 16;
        int limit = 3;

        List<Path> files = new ArrayList<>();
        for (int i = 0; i < fileCount; i++) {
            Path f = srcDir.resolve("file_" + i + ".dat");
            Files.writeString(f, "payload-" + i);
            files.add(f);
        }

        AtomicInteger currentRunning = new AtomicInteger(0);
        AtomicInteger peakRunning = new AtomicInteger(0);

        // Slow checker to overlap concurrent operations reliably and observe concurrency ceiling
        FileChecker slowChecker = new FileChecker(List.of("dat"), 1024 * 1024) {
            @Override
            public CheckResult check(Path path) {
                int now = currentRunning.incrementAndGet();
                peakRunning.accumulateAndGet(now, Math::max);
                try {
                    Thread.sleep(40);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    currentRunning.decrementAndGet();
                }
                return CheckResult.valid(name());
            }
        };

        try (Filer filer = Filer.builder()
                .maxConcurrency(limit)
                .maxPendingOperations(2) // Tight pending queue to exercise BLOCK_CALLER throttling!
                .backpressureStrategy(BackpressureStrategy.BLOCK_CALLER)
                .checkContent(true)
                .registerChecker(slowChecker)
                .build()) {
            List<CompletableFuture<OperationResult>> futures = files.stream()
                    .map(f -> filer.copyToDirectory(f, dstDir))
                    .toList();

            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();

            for (CompletableFuture<OperationResult> future : futures) {
                assertEquals(OperationStatus.COPIED, future.join().status());
            }
            assertTrue(peakRunning.get() <= limit,
                    "Active operations exceeded maxConcurrency: peak=" + peakRunning.get());
            assertTrue(peakRunning.get() >= 2,
                    "Expected parallel execution across multiple slots, peak=" + peakRunning.get());
            assertEquals(0, filer.activeOperations());
            assertEquals(0, filer.pendingOperations());
        }
    }

    @Test
    void rejectBackpressureStrategyEmitsBackpressureRejectedError(@TempDir Path tempDir) throws Exception {
        Path srcDir = Files.createDirectory(tempDir.resolve("src"));
        Path dstDir = Files.createDirectory(tempDir.resolve("dst"));
        for (int i = 0; i < 6; i++) {
            Files.writeString(srcDir.resolve("item_" + i + ".dat"), "x");
        }

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        FileChecker blockingChecker = new FileChecker(List.of("dat"), 1024 * 1024) {
            @Override
            public CheckResult check(Path path) {
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return CheckResult.valid(name());
            }
        };

        try (Filer filer = Filer.builder()
                .maxConcurrency(1)
                .maxPendingOperations(1)
                .backpressureStrategy(BackpressureStrategy.REJECT)
                .checkContent(true)
                .registerChecker(blockingChecker)
                .build()) {
            // #1 occupies the single active slot
            CompletableFuture<OperationResult> f1 = filer.copyToDirectory(srcDir.resolve("item_0.dat"), dstDir);
            assertTrue(entered.await(5, TimeUnit.SECONDS));

            // #2 occupies the single pending queue slot
            CompletableFuture<OperationResult> f2 = filer.copyToDirectory(srcDir.resolve("item_1.dat"), dstDir);

            // #3 overflows queue -> immediately rejected with BackpressureRejectedError
            CompletableFuture<OperationResult> f3 = filer.copyToDirectory(srcDir.resolve("item_2.dat"), dstDir);
            OperationResult rejected = f3.get(5, TimeUnit.SECONDS);
            assertEquals(OperationStatus.FAILED, rejected.status());
            assertTrue(rejected.terminalError() instanceof BackpressureRejectedError);

            release.countDown();
            assertEquals(OperationStatus.COPIED, f1.get(5, TimeUnit.SECONDS).status());
            assertEquals(OperationStatus.COPIED, f2.get(5, TimeUnit.SECONDS).status());
        }
    }

    /**
     * EN: Usage example demonstrating how callers traverse a directory tree externally while delegating
     * each single-file move to {@link Filer} with automatic backpressure (default concurrency = 5).
     * <p>
     * RU: Пример использования: вызывающая сторона сама обходит дерево каталогов, а каждый файл
     * асинхронно передаёт в {@link Filer} с автоматическим backpressure (по умолчанию 5 операций одновременно).
     */
    @Test
    void exampleMoveEntireDirectoryTreeUsingFiler(@TempDir Path tempDir) throws IOException {
        Path inbox = Files.createDirectories(tempDir.resolve("inbox"));
        Path archive = Files.createDirectories(tempDir.resolve("archive"));

        // Prepare sample nested directory structure including junk and partial files
        Files.createDirectories(inbox.resolve("2026/01"));
        Files.createDirectories(inbox.resolve("2026/02"));
        Files.writeString(inbox.resolve("2026/01/a.txt"), "alpha");
        Files.writeString(inbox.resolve("2026/01/Thumbs.db"), "windows-thumbnail-cache");
        Files.writeString(inbox.resolve("2026/02/b.txt"), "beta");
        Files.writeString(inbox.resolve("2026/02/downloading.part"), "partial");

        try (Filer filer = Filer.builder()
                .sourceBaseDir(inbox)
                .destinationBaseDir(archive)
                .maxConcurrency(5) // Default: at most 5 files moved concurrently
                .deleteIfNameMatchesGlob("Thumbs.db", "*.tmp")
                .skipIfNameMatchesGlob("*.part")
                .onError(TargetDirectoryMissingError.class, Handlers.createDirectoriesAndRetry())
                .build();
             Stream<Path> walk = Files.walk(inbox)) {

            // Non-blocking submission of every regular file relative to inbox
            List<CompletableFuture<OperationResult>> tasks = walk
                    .filter(Files::isRegularFile)
                    .map(inbox::relativize)
                    .map(filer::move)
                    .toList();

            // Wait for all single-file operations to complete and inspect results
            List<OperationResult> results = tasks.stream()
                    .map(CompletableFuture::join)
                    .toList();

            long moved = results.stream().filter(r -> r.status() == OperationStatus.MOVED).count();
            long deleted = results.stream().filter(r -> r.status() == OperationStatus.DELETED).count();
            long skipped = results.stream().filter(r -> r.status() == OperationStatus.SKIPPED).count();

            assertEquals(2, moved);
            assertEquals(1, deleted);
            assertEquals(1, skipped);
            assertEquals("alpha", Files.readString(archive.resolve("2026/01/a.txt")));
            assertEquals("beta", Files.readString(archive.resolve("2026/02/b.txt")));
            assertFalse(Files.exists(inbox.resolve("2026/01/Thumbs.db")));
            assertTrue(Files.exists(inbox.resolve("2026/02/downloading.part")));
        }
    }
}
