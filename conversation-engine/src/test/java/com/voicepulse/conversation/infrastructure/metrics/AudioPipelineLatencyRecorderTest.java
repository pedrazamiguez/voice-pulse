package com.voicepulse.conversation.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.HistogramSnapshot;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("AudioPipelineLatencyRecorder Tests")
class AudioPipelineLatencyRecorderTest {

    @Test
    @DisplayName("Records consumer_ack and worker_processed stages with p50/p95/p99 percentiles")
    void recordsStagesAndPublishesPercentiles() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        Instant fixedNow = Instant.parse("2026-12-06T08:00:00.100Z");
        Clock fixedClock = Clock.fixed(fixedNow, ZoneOffset.UTC);

        AudioPipelineLatencyRecorder recorder =
                new AudioPipelineLatencyRecorder(registry, fixedClock);
        recorder.recordConsumerAck(fixedNow.minusMillis(12));
        recorder.recordWorkerProcessed(fixedNow.minusMillis(35));

        Timer consumerTimer =
                registry.find(AudioPipelineLatencyRecorder.METRIC_E2E_INGESTION_SECONDS)
                        .tag("stage", AudioPipelineLatencyRecorder.STAGE_CONSUMER_ACK)
                        .timer();
        Timer workerTimer =
                registry.find(AudioPipelineLatencyRecorder.METRIC_E2E_INGESTION_SECONDS)
                        .tag("stage", AudioPipelineLatencyRecorder.STAGE_WORKER_PROCESSED)
                        .timer();

        assertThat(consumerTimer).isNotNull();
        assertThat(consumerTimer.count()).isEqualTo(1L);
        assertThat(consumerTimer.totalTime(TimeUnit.MILLISECONDS)).isEqualTo(12.0);

        assertThat(workerTimer).isNotNull();
        assertThat(workerTimer.count()).isEqualTo(1L);
        assertThat(workerTimer.totalTime(TimeUnit.MILLISECONDS)).isEqualTo(35.0);

        HistogramSnapshot snapshot = workerTimer.takeSnapshot();
        assertThat(snapshot.percentileValues()).hasSize(3);
        assertThat(snapshot.histogramCounts()).isNotEmpty();
    }

    @Test
    @DisplayName("Clamps negative clock skew durations to zero")
    void clampsNegativeClockSkewToZero() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        Instant fixedNow = Instant.parse("2026-12-06T08:00:00.000Z");
        Clock fixedClock = Clock.fixed(fixedNow, ZoneOffset.UTC);

        AudioPipelineLatencyRecorder recorder =
                new AudioPipelineLatencyRecorder(registry, fixedClock);
        recorder.recordConsumerAck(fixedNow.plusMillis(50));

        Timer consumerTimer =
                registry.find(AudioPipelineLatencyRecorder.METRIC_E2E_INGESTION_SECONDS)
                        .tag("stage", AudioPipelineLatencyRecorder.STAGE_CONSUMER_ACK)
                        .timer();

        assertThat(consumerTimer).isNotNull();
        assertThat(consumerTimer.count()).isEqualTo(1L);
        assertThat(consumerTimer.totalTime(TimeUnit.MILLISECONDS)).isZero();
    }
}
