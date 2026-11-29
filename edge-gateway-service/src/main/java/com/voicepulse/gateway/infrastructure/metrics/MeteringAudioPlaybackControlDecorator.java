package com.voicepulse.gateway.infrastructure.metrics;

import com.voicepulse.gateway.domain.ports.outbound.AudioPlaybackControlPort;
import com.voicepulse.shared.model.CallSessionId;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Non-blocking Micrometer decorator around {@link AudioPlaybackControlPort} recording barge-in
 * outbound buffer purge latency.
 */
public class MeteringAudioPlaybackControlDecorator implements AudioPlaybackControlPort {

    private static final String METRIC_BARGEIN_PURGE = "voicepulse_bargein_purge_seconds";

    private final AudioPlaybackControlPort delegate;
    private final Timer purgeLatencyTimer;

    /**
     * Creates a metering decorator wrapping {@link AudioPlaybackControlPort}.
     *
     * @param delegate underlying playback control adapter
     * @param meterRegistry Micrometer registry for recording purge latency
     */
    public MeteringAudioPlaybackControlDecorator(
            AudioPlaybackControlPort delegate, MeterRegistry meterRegistry) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
        this.purgeLatencyTimer =
                Timer.builder(METRIC_BARGEIN_PURGE)
                        .description("Latency distribution of playback interrupt buffer flush")
                        .register(meterRegistry);
    }

    @Override
    public void interruptPlayback(CallSessionId sessionId) {
        long startNanos = System.nanoTime();
        try {
            delegate.interruptPlayback(sessionId);
        } finally {
            purgeLatencyTimer.record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
        }
    }
}
