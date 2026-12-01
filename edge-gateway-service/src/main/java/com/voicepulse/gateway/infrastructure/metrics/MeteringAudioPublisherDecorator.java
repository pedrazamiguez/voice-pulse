package com.voicepulse.gateway.infrastructure.metrics;

import com.voicepulse.gateway.domain.ports.outbound.AudioFramePublisherPort;
import com.voicepulse.shared.model.AudioChunk;
import com.voicepulse.shared.model.CallId;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Non-blocking Micrometer decorator around {@link AudioFramePublisherPort} recording frame
 * ingestion throughput and publisher dispatch latency without blocking Netty event-loop threads.
 */
public class MeteringAudioPublisherDecorator implements AudioFramePublisherPort {

    private static final String METRIC_FRAMES_INGESTED = "voicepulse_audio_frames_ingested_total";
    private static final String METRIC_DISPATCH_LATENCY =
            "voicepulse_audio_publisher_dispatch_seconds";
    private static final String TAG_CODEC = "codec";
    private static final String CODEC_PCM_16K = "pcm_16k";

    private final AudioFramePublisherPort delegate;
    private final Counter ingestedFramesCounter;
    private final Timer dispatchLatencyTimer;

    /**
     * Creates a metering decorator wrapping the active {@link AudioFramePublisherPort} strategy.
     *
     * @param delegate underlying publisher strategy (Kafka or loopback)
     * @param meterRegistry Micrometer registry for recording counters and timers
     */
    public MeteringAudioPublisherDecorator(
            AudioFramePublisherPort delegate, MeterRegistry meterRegistry) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
        this.ingestedFramesCounter =
                Counter.builder(METRIC_FRAMES_INGESTED)
                        .description("Total inbound audio frames processed by the gateway")
                        .tag(TAG_CODEC, CODEC_PCM_16K)
                        .register(meterRegistry);
        this.dispatchLatencyTimer =
                Timer.builder(METRIC_DISPATCH_LATENCY)
                        .description("Time spent dispatching audio frames to the active publisher")
                        .register(meterRegistry);
    }

    @Override
    public void publishAudioFrame(CallId callId, long sequenceNumber, byte[] audioPayload) {
        long startNanos = System.nanoTime();
        try {
            delegate.publishAudioFrame(callId, sequenceNumber, audioPayload);
        } finally {
            ingestedFramesCounter.increment();
            dispatchLatencyTimer.record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
        }
    }

    @Override
    public void publishAudioChunk(AudioChunk chunk) {
        long startNanos = System.nanoTime();
        try {
            delegate.publishAudioChunk(chunk);
        } finally {
            ingestedFramesCounter.increment();
            dispatchLatencyTimer.record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
        }
    }
}
