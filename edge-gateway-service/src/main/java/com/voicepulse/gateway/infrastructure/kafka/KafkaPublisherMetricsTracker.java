package com.voicepulse.gateway.infrastructure.kafka;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/**
 * Thread-safe, lock-free telemetry tracker monitoring Kafka audio frame publishing attempts,
 * delivery success, broker failures, and microsecond latencies.
 */
@Component
public class KafkaPublisherMetricsTracker {

    private static final String METRIC_PUBLISH_SECONDS = "voicepulse_audio_publish_seconds";

    private final AtomicLong totalAttempts = new AtomicLong(0L);
    private final AtomicLong successfulFrames = new AtomicLong(0L);
    private final AtomicLong failedFrames = new AtomicLong(0L);
    private final AtomicLong totalLatencyMicros = new AtomicLong(0L);
    private final AtomicLong lastLatencyMicros = new AtomicLong(0L);
    private final AtomicReference<Timer> successTimer = new AtomicReference<>();
    private final AtomicReference<Timer> failureTimer = new AtomicReference<>();

    /**
     * Attaches a Micrometer {@link MeterRegistry} to record Kafka publish latency histograms.
     *
     * @param meterRegistry Micrometer registry
     */
    public void attachMeterRegistry(MeterRegistry meterRegistry) {
        Objects.requireNonNull(meterRegistry, "meterRegistry cannot be null");
        successTimer.set(
                Timer.builder(METRIC_PUBLISH_SECONDS)
                        .description("Kafka audio frame publish latency distribution")
                        .tag("outcome", "success")
                        .publishPercentileHistogram(true)
                        .publishPercentiles(0.5, 0.95, 0.99)
                        .serviceLevelObjectives(
                                Duration.ofMillis(1),
                                Duration.ofMillis(5),
                                Duration.ofMillis(15),
                                Duration.ofMillis(30),
                                Duration.ofMillis(50),
                                Duration.ofMillis(100),
                                Duration.ofMillis(250),
                                Duration.ofMillis(500),
                                Duration.ofSeconds(1),
                                Duration.ofSeconds(3))
                        .register(meterRegistry));
        failureTimer.set(
                Timer.builder(METRIC_PUBLISH_SECONDS)
                        .description("Kafka audio frame publish latency distribution")
                        .tag("outcome", "failure")
                        .publishPercentileHistogram(true)
                        .publishPercentiles(0.5, 0.95, 0.99)
                        .serviceLevelObjectives(
                                Duration.ofMillis(1),
                                Duration.ofMillis(5),
                                Duration.ofMillis(15),
                                Duration.ofMillis(30),
                                Duration.ofMillis(50),
                                Duration.ofMillis(100),
                                Duration.ofMillis(250),
                                Duration.ofMillis(500),
                                Duration.ofSeconds(1),
                                Duration.ofSeconds(3))
                        .register(meterRegistry));
    }

    /** Increments cumulative publishing attempt count. */
    public void recordAttempt() {
        totalAttempts.incrementAndGet();
    }

    /**
     * Records a successful delivery to Kafka with its observed round-trip latency.
     *
     * @param latencyMicros elapsed dispatch-to-broker round-trip latency in microseconds
     */
    public void recordSuccess(long latencyMicros) {
        long safeLatency = Math.max(0L, latencyMicros);
        successfulFrames.incrementAndGet();
        totalLatencyMicros.addAndGet(safeLatency);
        lastLatencyMicros.set(safeLatency);
        Timer timer = successTimer.get();
        if (timer != null) {
            timer.record(safeLatency, TimeUnit.MICROSECONDS);
        }
    }

    /**
     * Records a failed dispatch or timeout with observed latency.
     *
     * @param latencyMicros elapsed dispatch-to-failure latency in microseconds
     */
    public void recordFailure(long latencyMicros) {
        long safeLatency = Math.max(0L, latencyMicros);
        failedFrames.incrementAndGet();
        totalLatencyMicros.addAndGet(safeLatency);
        lastLatencyMicros.set(safeLatency);
        Timer timer = failureTimer.get();
        if (timer != null) {
            timer.record(safeLatency, TimeUnit.MICROSECONDS);
        }
    }

    /** Returns cumulative publish attempt count. */
    public long totalAttempts() {
        return totalAttempts.get();
    }

    /** Returns cumulative successful frame count. */
    public long successfulFrames() {
        return successfulFrames.get();
    }

    /** Returns cumulative failed frame count. */
    public long failedFrames() {
        return failedFrames.get();
    }

    /**
     * Produces an immutable point-in-time snapshot of cumulative publishing metrics.
     *
     * @return metrics snapshot
     */
    public KafkaProducerMetrics snapshot() {
        long attempts = totalAttempts.get();
        long success = successfulFrames.get();
        long failed = failedFrames.get();
        long last = lastLatencyMicros.get();
        long completed = success + failed;
        double avgMs =
                (completed > 0L) ? ((totalLatencyMicros.get() / (double) completed) / 1000.0) : 0.0;

        return new KafkaProducerMetrics(attempts, success, failed, last, avgMs);
    }

    /** Resets all internal atomic counters to zero. */
    public void reset() {
        totalAttempts.set(0L);
        successfulFrames.set(0L);
        failedFrames.set(0L);
        totalLatencyMicros.set(0L);
        lastLatencyMicros.set(0L);
    }
}
