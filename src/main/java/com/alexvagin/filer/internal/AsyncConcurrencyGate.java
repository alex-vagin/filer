package com.alexvagin.filer.internal;

import com.alexvagin.filer.BackpressureStrategy;
import com.alexvagin.filer.FilerException;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * EN: Concurrency limiter and backpressure gate controlling how many file operations execute simultaneously.
 * Guarantees at most {@code maxConcurrency} active operations at any moment while bounding queued tasks
 * according to {@link BackpressureStrategy} ({@code BLOCK_CALLER}, {@code REJECT}, or {@code UNBOUNDED}).
 * <p>
 * RU: Лимитер параллелизма и механизм backpressure для контроля одновременного числа файловых операций.
 * Гарантирует не более {@code maxConcurrency} активных операций одновременно и управляет очередью ожидания
 * согласно {@link BackpressureStrategy} ({@code BLOCK_CALLER}, {@code REJECT} или {@code UNBOUNDED}).
 */
public final class AsyncConcurrencyGate implements AutoCloseable {

    private final int maxConcurrency;
    private final int maxPendingOperations;
    private final BackpressureStrategy strategy;
    private final ExecutorService virtualExecutor;
    private final ExecutorService channelIoExecutor;
    private final ScheduledExecutorService delayScheduler;

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition spaceAvailable = lock.newCondition();
    private final ArrayDeque<QueuedTask<?>> pendingQueue = new ArrayDeque<>();
    private int activeCount = 0;
    private boolean closed = false;

    public AsyncConcurrencyGate(int maxConcurrency, int maxPendingOperations, BackpressureStrategy strategy) {
        if (maxConcurrency < 1) {
            throw new IllegalArgumentException("maxConcurrency must be >= 1: " + maxConcurrency);
        }
        if (maxPendingOperations < 0) {
            throw new IllegalArgumentException("maxPendingOperations must be >= 0: " + maxPendingOperations);
        }
        this.maxConcurrency = maxConcurrency;
        this.maxPendingOperations = maxPendingOperations;
        this.strategy = Objects.requireNonNull(strategy, "strategy must not be null");
        this.virtualExecutor = Executors.newVirtualThreadPerTaskExecutor();
        // EN: Small daemon pool dedicated to AsynchronousFileChannel completion callbacks.
        // RU: Компактный пул daemon-потоков для callback'ов AsynchronousFileChannel.
        int ioThreads = Math.max(2, Math.min(maxConcurrency, Runtime.getRuntime().availableProcessors()));
        this.channelIoExecutor = Executors.newFixedThreadPool(ioThreads, r -> {
            Thread t = new Thread(r, "filer-async-io");
            t.setDaemon(true);
            return t;
        });
        this.delayScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "filer-retry-timer");
            t.setDaemon(true);
            return t;
        });
    }

    public ExecutorService channelIoExecutor() {
        return channelIoExecutor;
    }

    public ScheduledExecutorService delayScheduler() {
        return delayScheduler;
    }

    public int activeOperations() {
        lock.lock();
        try {
            return activeCount;
        } finally {
            lock.unlock();
        }
    }

    public int pendingOperations() {
        lock.lock();
        try {
            return pendingQueue.size();
        } finally {
            lock.unlock();
        }
    }

    /**
     * EN: Submits a task subject to concurrency and backpressure limits.
     * The {@code taskFn} receives an {@link AtomicBoolean} cancellation flag and returns a future that completes
     * when the operation finishes.
     * <p>
     * RU: Отправляет задачу с учётом лимита параллелизма и стратегии backpressure.
     * Функция {@code taskFn} получает флаг отмены {@link AtomicBoolean} и возвращает future завершения операции.
     */
    public <T> CompletableFuture<T> submit(
            Function<AtomicBoolean, CompletableFuture<T>> taskFn,
            Supplier<CompletableFuture<T>> onRejected,
            Supplier<T> onCancelled
    ) {
        QueuedTask<T> task = new QueuedTask<>(taskFn);
        boolean launchNow = false;
        boolean rejected = false;

        lock.lock();
        try {
            if (closed) {
                throw new FilerException("Filer is closed and cannot accept new operations");
            }
            if (activeCount < maxConcurrency && pendingQueue.isEmpty()) {
                activeCount++;
                launchNow = true;
            } else {
                switch (strategy) {
                    case UNBOUNDED -> pendingQueue.addLast(task);
                    case REJECT -> {
                        if (pendingQueue.size() >= maxPendingOperations) {
                            rejected = true;
                        } else {
                            pendingQueue.addLast(task);
                        }
                    }
                    case BLOCK_CALLER -> {
                        while (!closed && activeCount >= maxConcurrency && pendingQueue.size() >= maxPendingOperations) {
                            try {
                                spaceAvailable.await();
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                task.cancelled.set(true);
                                task.result.complete(onCancelled.get());
                                return task.result;
                            }
                        }
                        if (closed) {
                            throw new FilerException("Filer was closed while waiting for backpressure slot");
                        }
                        if (activeCount < maxConcurrency && pendingQueue.isEmpty()) {
                            activeCount++;
                            launchNow = true;
                        } else {
                            pendingQueue.addLast(task);
                        }
                    }
                }
            }
        } finally {
            lock.unlock();
        }

        if (rejected) {
            // EN: Execute rejection handler asynchronously on virtual thread so caller never blocks.
            // RU: Выполняем обработчик отказа асинхронно на виртуальном потоке, не блокируя вызывающего.
            CompletableFuture<T> rejFuture = new CompletableFuture<>();
            virtualExecutor.execute(() -> {
                try {
                    onRejected.get().whenComplete((val, ex) -> {
                        if (ex != null) {
                            rejFuture.completeExceptionally(ex);
                        } else {
                            rejFuture.complete(val);
                        }
                    });
                } catch (Throwable t) {
                    rejFuture.completeExceptionally(t);
                }
            });
            return rejFuture;
        }

        // EN: Wire external cancellation from caller's CompletableFuture into the task flag and pending queue.
        // RU: Пробрасываем внешнюю отмену CompletableFuture во флаг задачи и очищаем очередь ожидания.
        task.result.whenComplete((v, ex) -> {
            if (task.result.isCancelled()) {
                task.cancelled.set(true);
                lock.lock();
                try {
                    if (pendingQueue.remove(task)) {
                        spaceAvailable.signal();
                    }
                } finally {
                    lock.unlock();
                }
            }
        });

        if (launchNow) {
            dispatch(task);
        }
        return task.result;
    }

    private <T> void dispatch(QueuedTask<T> task) {
        if (task.cancelled.get() || task.result.isCancelled()) {
            releasePermitAndDispatchNext();
            return;
        }
        try {
            virtualExecutor.execute(() -> {
                if (task.cancelled.get() || task.result.isCancelled()) {
                    releasePermitAndDispatchNext();
                    return;
                }
                try {
                    CompletableFuture<T> inner = task.taskFn.apply(task.cancelled);
                    inner.whenComplete((value, error) -> {
                        try {
                            if (error != null) {
                                task.result.completeExceptionally(error);
                            } else {
                                task.result.complete(value);
                            }
                        } finally {
                            releasePermitAndDispatchNext();
                        }
                    });
                } catch (Throwable t) {
                    try {
                        task.result.completeExceptionally(t);
                    } finally {
                        releasePermitAndDispatchNext();
                    }
                }
            });
        } catch (Throwable t) {
            try {
                task.result.completeExceptionally(t);
            } finally {
                releasePermitAndDispatchNext();
            }
        }
    }

    private void releasePermitAndDispatchNext() {
        QueuedTask<?> next = null;
        lock.lock();
        try {
            while (!pendingQueue.isEmpty() && !closed) {
                QueuedTask<?> candidate = pendingQueue.pollFirst();
                spaceAvailable.signal();
                if (!candidate.cancelled.get() && !candidate.result.isCancelled()) {
                    next = candidate;
                    break;
                }
            }
            if (next == null) {
                activeCount = Math.max(0, activeCount - 1);
                spaceAvailable.signalAll();
            }
        } finally {
            lock.unlock();
        }
        if (next != null) {
            dispatch(next);
        }
    }

    @Override
    public void close() {
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            while (!pendingQueue.isEmpty()) {
                QueuedTask<?> queued = pendingQueue.pollFirst();
                queued.cancelled.set(true);
                queued.result.cancel(true);
            }
            spaceAvailable.signalAll();
        } finally {
            lock.unlock();
        }

        virtualExecutor.shutdown();
        delayScheduler.shutdown();
        channelIoExecutor.shutdown();
        try {
            if (!virtualExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                virtualExecutor.shutdownNow();
            }
            if (!channelIoExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                channelIoExecutor.shutdownNow();
            }
            if (!delayScheduler.awaitTermination(2, TimeUnit.SECONDS)) {
                delayScheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            virtualExecutor.shutdownNow();
            channelIoExecutor.shutdownNow();
            delayScheduler.shutdownNow();
        }
    }

    private static final class QueuedTask<T> {
        final Function<AtomicBoolean, CompletableFuture<T>> taskFn;
        final CompletableFuture<T> result = new CompletableFuture<>();
        final AtomicBoolean cancelled = new AtomicBoolean(false);

        QueuedTask(Function<AtomicBoolean, CompletableFuture<T>> taskFn) {
            this.taskFn = taskFn;
        }
    }
}
