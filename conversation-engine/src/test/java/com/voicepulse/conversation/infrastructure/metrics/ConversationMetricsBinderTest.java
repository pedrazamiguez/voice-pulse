package com.voicepulse.conversation.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.conversation.infrastructure.kafka.sequence.MonotonicSequenceVerifier;
import com.voicepulse.shared.model.CallId;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.instancio.Instancio;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ConversationMetricsBinder Unit Tests")
class ConversationMetricsBinderTest {

    @Test
    @DisplayName("Binds sequence verifier anomaly counters and active session gauge")
    void bindTo_reflectsSequenceAnomalies() {
        MonotonicSequenceVerifier verifier = new MonotonicSequenceVerifier();
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        new ConversationMetricsBinder(verifier).bindTo(meterRegistry);

        CallId callId = Instancio.create(CallId.class);
        verifier.verify(callId, 0L);
        verifier.verify(callId, 2L); // gap (1 missing)
        verifier.verify(callId, 2L); // duplicate
        verifier.verify(callId, 1L); // out of order

        FunctionCounter outOfOrder =
                meterRegistry
                        .find("voicepulse_audio_frames_dropped_total")
                        .tag("reason", "out_of_order")
                        .functionCounter();
        FunctionCounter duplicate =
                meterRegistry
                        .find("voicepulse_audio_frames_dropped_total")
                        .tag("reason", "duplicate")
                        .functionCounter();
        FunctionCounter gap =
                meterRegistry
                        .find("voicepulse_audio_frames_dropped_total")
                        .tag("reason", "gap")
                        .functionCounter();
        Gauge activeSessions = meterRegistry.find("voicepulse_sequence_active_sessions").gauge();

        assertThat(outOfOrder).isNotNull();
        assertThat(outOfOrder.count()).isEqualTo(1.0);
        assertThat(duplicate).isNotNull();
        assertThat(duplicate.count()).isEqualTo(1.0);
        assertThat(gap).isNotNull();
        assertThat(gap.count()).isEqualTo(1.0);
        assertThat(activeSessions).isNotNull();
        assertThat(activeSessions.value()).isEqualTo(1.0);
    }
}
