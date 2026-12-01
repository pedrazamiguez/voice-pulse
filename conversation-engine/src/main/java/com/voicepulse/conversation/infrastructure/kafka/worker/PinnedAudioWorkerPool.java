package com.voicepulse.conversation.infrastructure.kafka.worker;

import com.voicepulse.shared.infrastructure.tracing.ContextPropagatingExecutor;
import com.voicepulse.shared.model.CallId;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;

/**
 * Bounded, pinned thread pool executor that guarantees strict sequential FIFO execution of audio
 * chunks for each individual call session.
 *
 * <p>Pins each {@link CallId} deterministically to an isolated single-thread {@link
 * ThreadPoolExecutor} backed by a bounded {@link ArrayBlockingQueue} via hash striping ({@code
 * Math.floorMod(callId.hashCode(), poolSize)}). Uses {@link ReentrantLock} for lifecycle operations
 * (zero Virtual Thread pinning) and {@link PinnedWorkerRejectionHandler} for partition-level
 * backpressure.
 */
@Slf4j
public class PinnedAudioWorkerPool implements SmartLifecycle, AutoCloseable {

    private final int poolSize;
    private final int queueCapacity;
    private final Duration offerTimeout;
    private final ThreadPoolExecutor[] rawExecutors;
    private final ExecutorService[] workers;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicLong saturationEvents = new AtomicLong(0L);
    private final AtomicLong rejectedTasks = new AtomicLong(0L);
    private final ReentrantLock lifecycleLock = new ReentrantLock();

    public PinnedAudioWorkerPool(int poolSize) {
        this(poolSize, 1024, Duration.ofMillis(25));
    }

    public PinnedAudioWorkerPool(int poolSize, int queueCapacity, Duration offerTimeout) {
        if (poolSize <= 0) {
            throw new IllegalArgumentException("poolSize must be positive: " + poolSize);
        }
        if (queueCapacity <= 0) {
            throw new IllegalArgumentException("queueCapacity must be positive: " + queueCapacity);
        }
        this.offerTimeout = Objects.requireNonNull(offerTimeout, "offerTimeout cannot be null");
        if (offerTimeout.isNegative()) {
            throw new IllegalArgumentException(
                    "offerTimeout must be non-negative: " + offerTimeout);
        }
        this.poolSize = poolSize;
        this.queueCapacity = queueCapacity;
        this.rawExecutors = new ThreadPoolExecutor[poolSize];
        this.workers = new ExecutorService[poolSize];
        initWorkers();
    }

    private void initWorkers() {
        lifecycleLock.lock();
        try {
            if (running.compareAndSet(false, true)) {
                PinnedWorkerRejectionHandler rejectionHandler =
                        new PinnedWorkerRejectionHandler(
                                offerTimeout, saturationEvents, rejectedTasks);
                for (int i = 0; i < poolSize; i++) {
                    final int workerId = i;
                    ThreadFactory factory =
                            runnable -> {
                                Thread thread = new Thread(runnable);
                                thread.setName("audio-worker-" + workerId);
                                thread.setDaemon(true);
                                return thread;
                            };
                    ThreadPoolExecutor executor =
                            new ThreadPoolExecutor(
                                    1,
                                    1,
                                    0L,
                                    TimeUnit.MILLISECONDS,
                                    new ArrayBlockingQueue<>(queueCapacity),
                                    factory,
                                    rejectionHandler);
                    rawExecutors[i] = executor;
                    workers[i] = ContextPropagatingExecutor.wrap(executor);
                }
                log.info(
                        "Initialized PinnedAudioWorkerPool: poolSize={}, queueCapacity={},"
                                + " offerTimeoutMs={}",
                        poolSize,
                        queueCapacity,
                        offerTimeout.toMillis());
            }
        } finally {
            lifecycleLock.unlock();
        }
    }

    /**
     * Dispatches a task to the pinned worker thread assigned to the specified call ID.
     *
     * @param callId call session identifier used for thread pinning
     * @param task sequential processing task to execute
     * @return future completing when the task finishes execution
     */
    public CompletableFuture<Void> dispatch(CallId callId, Runnable task) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(task, "task cannot be null");

        if (!running.get()) {
            throw new IllegalStateException("PinnedAudioWorkerPool is not running");
        }

        int index = getWorkerIndex(callId);
        return CompletableFuture.runAsync(
                () -> {
                    try {
                        task.run();
                    } catch (Throwable t) {
                        log.error("Uncaught exception executing task for callId={}", callId, t);
                        throw t;
                    }
                },
                workers[index]);
    }

    /**
     * Returns the worker index assigned to the given call ID.
     *
     * @param callId call session identifier
     * @return worker index in range {@code [0, poolSize - 1]}
     */
    public int getWorkerIndex(CallId callId) {
        Objects.requireNonNull(callId, "callId cannot be null");
        return Math.floorMod(callId.hashCode(), poolSize);
    }

    /**
     * Returns the name of the worker thread pinned for the given call ID.
     *
     * @param callId call session identifier
     * @return thread name prefix followed by worker index
     */
    public String getAssignedThreadName(CallId callId) {
        return "audio-worker-" + getWorkerIndex(callId);
    }

    /** Returns the configured worker pool capacity. */
    public int poolSize() {
        return poolSize;
    }

    /** Returns the configured per-stripe bounded queue capacity. */
    public int queueCapacity() {
        return queueCapacity;
    }

    /** Returns the current queue depth for the specified worker stripe index. */
    public int queueDepth(int workerIndex) {
        if (workerIndex < 0 || workerIndex >= poolSize) {
            throw new IllegalArgumentException("Invalid workerIndex: " + workerIndex);
        }
        ThreadPoolExecutor executor = rawExecutors[workerIndex];
        return executor != null ? executor.getQueue().size() : 0;
    }

    /** Returns total queued tasks across all worker stripes. */
    public int totalQueuedTasks() {
        int total = 0;
        for (int i = 0; i < poolSize; i++) {
            ThreadPoolExecutor executor = rawExecutors[i];
            if (executor != null) {
                total += executor.getQueue().size();
            }
        }
        return total;
    }

    /** Returns cumulative count of bounded-queue saturation events. */
    public long saturationEvents() {
        return saturationEvents.get();
    }

    /** Returns cumulative count of tasks shed after offer timeout. */
    public long rejectedTasks() {
        return rejectedTasks.get();
    }

    @Override
    public void start() {
        initWorkers();
    }

    @Override
    public void stop() {
        lifecycleLock.lock();
        try {
            if (running.compareAndSet(true, false)) {
                log.info("Shutting down PinnedAudioWorkerPool...");
                for (int i = 0; i < poolSize; i++) {
                    if (workers[i] != null) {
                        workers[i].shutdown();
                        try {
                            if (!workers[i].awaitTermination(5, TimeUnit.SECONDS)) {
                                workers[i].shutdownNow();
                            }
                        } catch (InterruptedException e) {
                            workers[i].shutdownNow();
                            Thread.currentThread().interrupt();
                        }
                    }
                }
                log.info("PinnedAudioWorkerPool shut down successfully");
            }
        } finally {
            lifecycleLock.unlock();
        }
    }

    @Override
    public void stop(Runnable callback) {
        stop();
        callback.run();
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE - 100;
    }

    @Override
    public void close() {
        stop();
    }
}
