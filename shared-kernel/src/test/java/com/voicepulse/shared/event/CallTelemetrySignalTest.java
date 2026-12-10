package com.voicepulse.shared.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("CallTelemetrySignal Queued Factory Tests")
class CallTelemetrySignalTest {

    private static final CallId CALL_ID = CallId.generate();
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    @DisplayName("handoffQueued creates QUEUED signal within the 25-word brevity limit")
    void handoffQueuedCreatesQueuedSignal() {
        CallTelemetrySignal signal = CallTelemetrySignal.handoffQueued(CALL_ID, 7L, NOW, 2);

        assertThat(signal.telemetryType()).isEqualTo(CallTelemetryType.HANDOFF_QUEUED);
        assertThat(signal.state()).isEqualTo("QUEUED");
        assertThat(signal.speaker()).isEqualTo("BOT");
        assertThat(signal.text()).contains("position 3");
        assertThat(signal.text().trim().split("\\s+").length).isLessThanOrEqualTo(25);
        assertThat(signal.sequenceNumber()).isEqualTo(7L);
    }

    @Test
    @DisplayName("handoffQueued rejects negative queue position")
    void handoffQueuedRejectsNegativePosition() {
        assertThatThrownBy(() -> CallTelemetrySignal.handoffQueued(CALL_ID, 1L, NOW, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("queuePosition");
    }
}
