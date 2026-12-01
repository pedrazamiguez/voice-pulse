package com.voicepulse.conversation.infrastructure.kafka.worker;

import com.voicepulse.conversation.domain.ports.outbound.CallControlDispatcherPort;
import com.voicepulse.conversation.infrastructure.kafka.config.WorkerBackpressureProperties;
import com.voicepulse.shared.event.BackpressureSignal;
import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;

/**
 * Evaluates per-stripe worker queue fill ratios against configured high/low watermarks using
 * hysteresis to emit {@link BackpressureSignal} events on state transitions.
 */
@Slf4j
public class WorkerBackpressureMonitor {

    private final CallControlDispatcherPort callControlDispatcher;
    private final WorkerBackpressureProperties properties;
    private final AtomicBoolean[] stripeBackpressureActive;
    private final AtomicInteger activeBackpressureStripes = new AtomicInteger(0);
    private final AtomicLong sequenceGenerator = new AtomicLong(0L);

    public WorkerBackpressureMonitor(
            CallControlDispatcherPort callControlDispatcher,
            WorkerBackpressureProperties properties,
            int poolSize) {
        this.callControlDispatcher =
                Objects.requireNonNull(
                        callControlDispatcher, "callControlDispatcher cannot be null");
        this.properties = Objects.requireNonNull(properties, "properties cannot be null");
        if (poolSize <= 0) {
            throw new IllegalArgumentException("poolSize must be positive: " + poolSize);
        }
        this.stripeBackpressureActive = new AtomicBoolean[poolSize];
        for (int i = 0; i < poolSize; i++) {
            this.stripeBackpressureActive[i] = new AtomicBoolean(false);
        }
    }

    /**
     * Evaluates the stripe fill ratio and dispatches a {@link BackpressureSignal} when crossing
     * high or low watermark thresholds.
     *
     * @param callId call identifier triggering the evaluation
     * @param stripeIndex worker stripe index
     * @param queueSize current queue depth of the stripe
     * @param queueCapacity configured capacity of the stripe queue
     */
    public void evaluateAndSignal(
            CallId callId, int stripeIndex, int queueSize, int queueCapacity) {
        Objects.requireNonNull(callId, "callId cannot be null");
        if (stripeIndex < 0 || stripeIndex >= stripeBackpressureActive.length) {
            throw new IllegalArgumentException("Invalid stripeIndex: " + stripeIndex);
        }
        if (queueCapacity <= 0) {
            return;
        }

        int fillRatioPercent = Math.min(100, Math.max(0, (queueSize * 100) / queueCapacity));
        AtomicBoolean activeFlag = stripeBackpressureActive[stripeIndex];

        if (fillRatioPercent >= properties.highWatermarkPercent()
                && activeFlag.compareAndSet(false, true)) {
            activeBackpressureStripes.incrementAndGet();
            emitSignal(callId, true, fillRatioPercent, stripeIndex);
        } else if (fillRatioPercent <= properties.lowWatermarkPercent()
                && activeFlag.compareAndSet(true, false)) {
            activeBackpressureStripes.updateAndGet(current -> Math.max(0, current - 1));
            emitSignal(callId, false, fillRatioPercent, stripeIndex);
        }
    }

    private void emitSignal(
            CallId callId, boolean pauseRequested, int fillRatioPercent, int stripeIndex) {
        long seq = sequenceGenerator.getAndIncrement();
        BackpressureSignal signal =
                new BackpressureSignal(
                        callId, seq, Instant.now(), pauseRequested, fillRatioPercent);
        try {
            callControlDispatcher.dispatch(signal);
            log.info(
                    "Emitted BackpressureSignal: callId={}, stripe={}, pause={}, fillRatio={}%",
                    callId, stripeIndex, pauseRequested, fillRatioPercent);
        } catch (Exception ex) {
            log.warn(
                    "Failed to dispatch BackpressureSignal for callId {}: {}",
                    callId,
                    ex.getMessage());
        }
    }

    /** Returns the number of worker stripes currently in active backpressure state. */
    public int activeBackpressureStripeCount() {
        return activeBackpressureStripes.get();
    }

    /** Returns whether the specified stripe is currently in backpressure state. */
    public boolean isStripeBackpressureActive(int stripeIndex) {
        if (stripeIndex < 0 || stripeIndex >= stripeBackpressureActive.length) {
            return false;
        }
        return stripeBackpressureActive[stripeIndex].get();
    }
}
