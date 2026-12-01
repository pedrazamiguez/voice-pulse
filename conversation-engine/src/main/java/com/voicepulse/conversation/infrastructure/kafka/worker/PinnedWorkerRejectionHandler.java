package com.voicepulse.conversation.infrastructure.kafka.worker;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;

/**
 * Bounded-queue {@link RejectedExecutionHandler} for {@link PinnedAudioWorkerPool} stripes.
 *
 * <p>Attempts a timed {@code offer(task, offerTimeout)} on the caller (Kafka consumer) thread to
 * apply natural partition-level backpressure without breaking strict per-{@code callId} FIFO
 * ordering. If the offer times out, the task is shed cleanly and saturation/rejection counters are
 * incremented.
 */
@Slf4j
public class PinnedWorkerRejectionHandler implements RejectedExecutionHandler {

    private final Duration offerTimeout;
    private final AtomicLong saturationEvents;
    private final AtomicLong rejectedTasks;

    public PinnedWorkerRejectionHandler(
            Duration offerTimeout, AtomicLong saturationEvents, AtomicLong rejectedTasks) {
        this.offerTimeout = Objects.requireNonNull(offerTimeout, "offerTimeout cannot be null");
        this.saturationEvents =
                Objects.requireNonNull(saturationEvents, "saturationEvents cannot be null");
        this.rejectedTasks = Objects.requireNonNull(rejectedTasks, "rejectedTasks cannot be null");
    }

    @Override
    public void rejectedExecution(Runnable task, ThreadPoolExecutor executor) {
        if (executor.isShutdown()) {
            rejectedTasks.incrementAndGet();
            return;
        }

        saturationEvents.incrementAndGet();
        long timeoutMillis = offerTimeout.toMillis();
        if (timeoutMillis <= 0L) {
            rejectedTasks.incrementAndGet();
            log.warn("Worker stripe queue saturated; shedding task immediately");
            return;
        }

        try {
            boolean accepted =
                    executor.getQueue().offer(task, timeoutMillis, TimeUnit.MILLISECONDS);
            if (!accepted) {
                rejectedTasks.incrementAndGet();
                log.warn(
                        "Worker stripe queue remained saturated after {} ms; shedding task",
                        timeoutMillis);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            rejectedTasks.incrementAndGet();
            log.warn("Interrupted while waiting to enqueue task on saturated worker stripe");
        }
    }
}
