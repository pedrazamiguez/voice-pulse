package com.voicepulse.gateway.infrastructure.fallback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.shared.model.CallSessionId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("NoOpBotAudioDeliveryPort Fallback Unit Tests")
class NoOpBotAudioDeliveryPortTest {

    private final NoOpBotAudioDeliveryPort port = new NoOpBotAudioDeliveryPort();

    @Test
    @DisplayName("deliverAudioFrame returns false cleanly without throwing")
    void deliverAudioFrameReturnsFalse() {
        CallSessionId sessionId = CallSessionId.generate();

        boolean delivered = port.deliverAudioFrame(sessionId, new byte[640]);

        assertThat(delivered).isFalse();
    }

    @Test
    @DisplayName("deliverAudioFrame rejects null sessionId and null pcmData")
    void deliverAudioFrameRejectsNulls() {
        CallSessionId sessionId = CallSessionId.generate();

        assertThatThrownBy(() -> port.deliverAudioFrame(null, new byte[640]))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("sessionId cannot be null");

        assertThatThrownBy(() -> port.deliverAudioFrame(sessionId, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("pcmData cannot be null");
    }
}
