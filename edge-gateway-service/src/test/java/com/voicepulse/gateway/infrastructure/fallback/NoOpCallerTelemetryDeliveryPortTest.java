package com.voicepulse.gateway.infrastructure.fallback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.shared.event.CallTelemetrySignal;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("NoOpCallerTelemetryDeliveryPort Tests")
class NoOpCallerTelemetryDeliveryPortTest {

    private final NoOpCallerTelemetryDeliveryPort port = new NoOpCallerTelemetryDeliveryPort();

    @Test
    @DisplayName("returns false safely without throwing on valid telemetry signal")
    void returnsFalseSafely() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        CallTelemetrySignal signal =
                CallTelemetrySignal.callState(callId, 1L, Instant.now(), "GREETING");

        assertThat(port.deliverTelemetry(sessionId, signal)).isFalse();
    }

    @Test
    @DisplayName("rejects null sessionId or signal")
    void rejectsNulls() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        CallTelemetrySignal signal =
                CallTelemetrySignal.callState(callId, 1L, Instant.now(), "GREETING");

        assertThatThrownBy(() -> port.deliverTelemetry(null, signal))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> port.deliverTelemetry(sessionId, null))
                .isInstanceOf(NullPointerException.class);
    }
}
