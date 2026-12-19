package com.alexvagin.filer.internal;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.channels.CompletionHandler;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * EN: Non-blocking file copy and byte-by-byte file comparison engine built on NIO.2 {@link AsynchronousFileChannel}
 * and reusable direct {@link ByteBuffer}s. Handles partial writes, cancellation, and trampoline depth protection
 * so large multi-gigabyte files never cause stack overflows.
 * <p>
 * RU: Неблокирующий движок копирования и побайтового сравнения файлов на базе NIO.2 {@link AsynchronousFileChannel}
 * и переиспользуемых прямых {@link ByteBuffer}. Корректно обрабатывает частичную запись, отмену и защищён
 * от переполнения стека на многогигабайтных файлах.
 */
public final class AsyncFileTransfer {

    private static final int MAX_INLINE_DEPTH = 32;

    private AsyncFileTransfer() {
    }

    /**
     * EN: Asynchronously copies all bytes from {@code source} to an existing empty {@code destination} file.
     * RU: Асинхронно копирует все байты из {@code source} в существующий пустой целевой файл {@code destination}.
     */
    public static CompletableFuture<Long> copyAsync(
            Path source,
            Path destination,
            int bufferSize,
            AtomicBoolean cancelled,
            ExecutorService ioExecutor
    ) {
        CompletableFuture<Long> result = new CompletableFuture<>();
        AsynchronousFileChannel srcChannel = null;
        AsynchronousFileChannel dstChannel = null;
        try {
            srcChannel = AsynchronousFileChannel.open(source, Set.of(StandardOpenOption.READ), ioExecutor);
            dstChannel = AsynchronousFileChannel.open(
                    destination,
                    Set.of(StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING),
                    ioExecutor);
        } catch (IOException e) {
            closeQuietly(srcChannel);
            closeQuietly(dstChannel);
            result.completeExceptionally(e);
            return result;
        }

        final AsynchronousFileChannel src = srcChannel;
        final AsynchronousFileChannel dst = dstChannel;
        final ByteBuffer buffer = ByteBuffer.allocateDirect(bufferSize);

        result.whenComplete((v, ex) -> {
            closeQuietly(src);
            closeQuietly(dst);
        });

        CopyPump pump = new CopyPump(src, dst, buffer, cancelled, ioExecutor, result);
        pump.readNext(0L, 0);
        return result;
    }

    /**
     * EN: Asynchronously compares two files byte-by-byte using {@link AsynchronousFileChannel} and SIMD
     * {@link ByteBuffer#mismatch(ByteBuffer)}. Returns {@code -1L} if both files are identical, or the
     * 0-based byte offset of the first differing byte.
     * <p>
     * RU: Асинхронно сравнивает два файла побайтово через {@link AsynchronousFileChannel} и SIMD-метод
     * {@link ByteBuffer#mismatch(ByteBuffer)}. Возвращает {@code -1L}, если файлы идентичны, либо смещение
     * первого отличающегося байта.
     */
    public static CompletableFuture<Long> findFirstMismatchAsync(
            Path first,
            Path second,
            int bufferSize,
            AtomicBoolean cancelled,
            ExecutorService ioExecutor
    ) {
        CompletableFuture<Long> result = new CompletableFuture<>();
        AsynchronousFileChannel chA = null;
        AsynchronousFileChannel chB = null;
        try {
            chA = AsynchronousFileChannel.open(first, Set.of(StandardOpenOption.READ), ioExecutor);
            chB = AsynchronousFileChannel.open(second, Set.of(StandardOpenOption.READ), ioExecutor);
            long sizeA = chA.size();
            long sizeB = chB.size();
            if (sizeA == 0 && sizeB == 0) {
                closeQuietly(chA);
                closeQuietly(chB);
                result.complete(-1L);
                return result;
            }
        } catch (IOException e) {
            closeQuietly(chA);
            closeQuietly(chB);
            result.completeExceptionally(e);
            return result;
        }

        final AsynchronousFileChannel a = chA;
        final AsynchronousFileChannel b = chB;
        final ByteBuffer bufA = ByteBuffer.allocateDirect(bufferSize);
        final ByteBuffer bufB = ByteBuffer.allocateDirect(bufferSize);

        result.whenComplete((v, ex) -> {
            closeQuietly(a);
            closeQuietly(b);
        });

        ComparePump pump = new ComparePump(a, b, bufA, bufB, cancelled, ioExecutor, result);
        pump.compareAt(0L, 0);
        return result;
    }

    private static CompletableFuture<Integer> readFullChunk(
            AsynchronousFileChannel channel,
            ByteBuffer buffer,
            long startPos,
            AtomicBoolean cancelled
    ) {
        CompletableFuture<Integer> future = new CompletableFuture<>();
        buffer.clear();
        readChunkLoop(channel, buffer, startPos, 0, cancelled, future);
        return future;
    }

    private static void readChunkLoop(
            AsynchronousFileChannel channel,
            ByteBuffer buffer,
            long position,
            int totalRead,
            AtomicBoolean cancelled,
            CompletableFuture<Integer> future
    ) {
        if (cancelled.get()) {
            future.completeExceptionally(new CancellationException("File comparison cancelled"));
            return;
        }
        channel.read(buffer, position, null, new CompletionHandler<Integer, Void>() {
            @Override
            public void completed(Integer n, Void attachment) {
                if (n <= 0) {
                    future.complete(totalRead);
                    return;
                }
                int newTotal = totalRead + n;
                if (buffer.hasRemaining()) {
                    readChunkLoop(channel, buffer, position + n, newTotal, cancelled, future);
                } else {
                    future.complete(newTotal);
                }
            }

            @Override
            public void failed(Throwable exc, Void attachment) {
                future.completeExceptionally(exc);
            }
        });
    }

    private static void closeQuietly(AsynchronousFileChannel channel) {
        if (channel != null) {
            try {
                channel.close();
            } catch (IOException ignored) {
                // EN: Suppress secondary close errors. / RU: Подавляем вторичные ошибки при закрытии канала.
            }
        }
    }

    private static final class CopyPump {
        private final AsynchronousFileChannel src;
        private final AsynchronousFileChannel dst;
        private final ByteBuffer buffer;
        private final AtomicBoolean cancelled;
        private final ExecutorService ioExecutor;
        private final CompletableFuture<Long> result;

        CopyPump(AsynchronousFileChannel src, AsynchronousFileChannel dst, ByteBuffer buffer,
                 AtomicBoolean cancelled, ExecutorService ioExecutor, CompletableFuture<Long> result) {
            this.src = src;
            this.dst = dst;
            this.buffer = buffer;
            this.cancelled = cancelled;
            this.ioExecutor = ioExecutor;
            this.result = result;
        }

        void readNext(long position, int depth) {
            if (cancelled.get()) {
                result.completeExceptionally(new CancellationException("File copy cancelled"));
                return;
            }
            if (depth > MAX_INLINE_DEPTH) {
                ioExecutor.execute(() -> readNext(position, 0));
                return;
            }
            buffer.clear();
            src.read(buffer, position, null, new CompletionHandler<Integer, Void>() {
                @Override
                public void completed(Integer bytesRead, Void attachment) {
                    if (cancelled.get()) {
                        result.completeExceptionally(new CancellationException("File copy cancelled"));
                        return;
                    }
                    if (bytesRead == -1) {
                        result.complete(position);
                        return;
                    }
                    if (bytesRead == 0) {
                        readNext(position, depth + 1);
                        return;
                    }
                    buffer.flip();
                    writeRemaining(position, position + bytesRead, depth + 1);
                }

                @Override
                public void failed(Throwable exc, Void attachment) {
                    result.completeExceptionally(exc);
                }
            });
        }

        private void writeRemaining(long writePos, long nextReadPos, int depth) {
            if (cancelled.get()) {
                result.completeExceptionally(new CancellationException("File copy cancelled"));
                return;
            }
            dst.write(buffer, writePos, null, new CompletionHandler<Integer, Void>() {
                @Override
                public void completed(Integer written, Void attachment) {
                    if (cancelled.get()) {
                        result.completeExceptionally(new CancellationException("File copy cancelled"));
                        return;
                    }
                    if (buffer.hasRemaining()) {
                        writeRemaining(writePos + written, nextReadPos, depth + 1);
                    } else {
                        readNext(nextReadPos, depth + 1);
                    }
                }

                @Override
                public void failed(Throwable exc, Void attachment) {
                    result.completeExceptionally(exc);
                }
            });
        }
    }

    private static final class ComparePump {
        private final AsynchronousFileChannel a;
        private final AsynchronousFileChannel b;
        private final ByteBuffer bufA;
        private final ByteBuffer bufB;
        private final AtomicBoolean cancelled;
        private final ExecutorService ioExecutor;
        private final CompletableFuture<Long> result;

        ComparePump(AsynchronousFileChannel a, AsynchronousFileChannel b, ByteBuffer bufA, ByteBuffer bufB,
                    AtomicBoolean cancelled, ExecutorService ioExecutor, CompletableFuture<Long> result) {
            this.a = a;
            this.b = b;
            this.bufA = bufA;
            this.bufB = bufB;
            this.cancelled = cancelled;
            this.ioExecutor = ioExecutor;
            this.result = result;
        }

        void compareAt(long offset, int depth) {
            if (cancelled.get()) {
                result.completeExceptionally(new CancellationException("File comparison cancelled"));
                return;
            }
            if (depth > MAX_INLINE_DEPTH) {
                ioExecutor.execute(() -> compareAt(offset, 0));
                return;
            }
            CompletableFuture<Integer> readA = readFullChunk(a, bufA, offset, cancelled);
            CompletableFuture<Integer> readB = readFullChunk(b, bufB, offset, cancelled);
            CompletableFuture.allOf(readA, readB).whenComplete((ignored, ex) -> {
                if (ex != null) {
                    result.completeExceptionally(ex);
                    return;
                }
                int lenA = readA.join();
                int lenB = readB.join();
                if (lenA == 0 && lenB == 0) {
                    result.complete(-1L);
                    return;
                }
                bufA.flip();
                bufB.flip();
                int mismatch = bufA.mismatch(bufB);
                if (mismatch != -1) {
                    result.complete(offset + mismatch);
                    return;
                }
                compareAt(offset + lenA, depth + 1);
            });
        }
    }
}
