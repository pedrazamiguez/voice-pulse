package com.voicepulse.conversation.infrastructure.metrics;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Micrometer latency recorder publishing {@code voicepulse_audio_e2e_ingestion_seconds} across
 * {@code consumer_ack} (WebSocket ingress to Kafka consumer receipt) and {@code worker_processed}
 * (WebSocket ingress to pinned worker domain execution completion) stages.
 */
@Component
public class AudioPipelineLatencyRecorder {

    static final String METRIC_E2E_INGESTION_SECONDS = "voicepulse_audio_e2e_ingestion_seconds";
    static final String STAGE_CONSUMER_ACK = "consumer_ack";
    static final String STAGE_WORKER_PROCESSED = "worker_processed";

    private final Clock clock;
    private final Timer consumerAckTimer;
    private final Timer workerProcessedTimer;

    @Autowired
    public AudioPipelineLatencyRecorder(ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this(
                Objects.requireNonNull(
                                meterRegistryProvider, "meterRegistryProvider cannot be null")
                        .getIfAvailable(),
                Clock.systemUTC());
    }

    /**
     * Creates a latency recorder bound to the given {@link MeterRegistry} and {@link Clock}.
     *
     * @param meterRegistry Micrometer registry (nullable when metrics are disabled in slice tests)
     * @param clock clock used to compute elapsed ingestion duration
     */
    public AudioPipelineLatencyRecorder(MeterRegistry meterRegistry, Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock cannot be null");
        if (meterRegistry != null) {
            this.consumerAckTimer = buildStageTimer(meterRegistry, STAGE_CONSUMER_ACK);
            this.workerProcessedTimer = buildStageTimer(meterRegistry, STAGE_WORKER_PROCESSED);
        } else {
            this.consumerAckTimer = null;
            this.workerProcessedTimer = null;
        }
    }

    /**
     * Records end-to-end latency from WebSocket ingress timestamp to Kafka consumer receipt.
     *
     * @param ingressTimestamp timestamp recorded when the frame entered {@code
     *     edge-gateway-service}
     */
    public void recordConsumerAck(Instant ingressTimestamp) {
        recordStage(consumerAckTimer, ingressTimestamp);
    }

    /**
     * Records end-to-end latency from WebSocket ingress timestamp to pinned worker completion.
     *
     * @param ingressTimestamp timestamp recorded when the frame entered {@code
     *     edge-gateway-service}
     */
    public void recordWorkerProcessed(Instant ingressTimestamp) {
        recordStage(workerProcessedTimer, ingressTimestamp);
    }

    private void recordStage(Timer timer, Instant ingressTimestamp) {
        Objects.requireNonNull(ingressTimestamp, "ingressTimestamp cannot be null");
        if (timer == null) {
            return;
        }
        Duration elapsed = Duration.between(ingressTimestamp, clock.instant());
        if (elapsed.isNegative()) {
            elapsed = Duration.ZERO;
        }
        timer.record(elapsed);
    }

    private static Timer buildStageTimer(MeterRegistry meterRegistry, String stage) {
        return Timer.builder(METRIC_E2E_INGESTION_SECONDS)
                .description(
                        "End-to-end audio ingestion latency from gateway WebSocket ingress to"
                                + " conversation-engine")
                .tag("stage", stage)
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
                .register(meterRegistry);
    }
}
