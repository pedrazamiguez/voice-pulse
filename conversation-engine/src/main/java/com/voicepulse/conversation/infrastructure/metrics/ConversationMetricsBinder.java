package com.voicepulse.conversation.infrastructure.metrics;

import com.voicepulse.conversation.infrastructure.kafka.sequence.MonotonicSequenceVerifier;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Micrometer {@link MeterBinder} reconciling {@link MonotonicSequenceVerifier} atomic counters into
 * Prometheus-compatible dropped-frame and active-session metrics.
 */
@Component
@RequiredArgsConstructor
public class ConversationMetricsBinder implements MeterBinder {

    private final @NonNull MonotonicSequenceVerifier sequenceVerifier;

    @Override
    public void bindTo(MeterRegistry registry) {
        FunctionCounter.builder(
                        "voicepulse_audio_frames_dropped_total",
                        sequenceVerifier,
                        MonotonicSequenceVerifier::totalOutOfOrderCount)
                .description("Audio frames dropped or flagged due to sequence violations")
                .tag("reason", "out_of_order")
                .register(registry);

        FunctionCounter.builder(
                        "voicepulse_audio_frames_dropped_total",
                        sequenceVerifier,
                        MonotonicSequenceVerifier::totalDuplicateCount)
                .description("Audio frames dropped or flagged due to sequence violations")
                .tag("reason", "duplicate")
                .register(registry);

        FunctionCounter.builder(
                        "voicepulse_audio_frames_dropped_total",
                        sequenceVerifier,
                        MonotonicSequenceVerifier::totalMissingFrames)
                .description("Audio frames dropped or flagged due to sequence violations")
                .tag("reason", "gap")
                .register(registry);

        Gauge.builder(
                        "voicepulse_sequence_active_sessions",
                        sequenceVerifier,
                        MonotonicSequenceVerifier::activeSessionCount)
                .description("Active call sessions tracked by sequence verifier")
                .register(registry);
    }
}
