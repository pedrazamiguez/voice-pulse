package com.voicepulse.gateway.infrastructure.fallback;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.instancio.Select.field;

import com.voicepulse.shared.event.CallStarted;
import com.voicepulse.shared.event.CallTerminated;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import org.instancio.Instancio;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("NoOpCallControlPublisherPort Null Object Tests")
class NoOpCallControlPublisherPortTest {

    private final NoOpCallControlPublisherPort port = new NoOpCallControlPublisherPort();

    @Test
    @DisplayName("publishCallStarted and publishCallTerminated execute safely without throwing")
    void publishesSafelyAsNullObject() {
        CallId callId = CallId.generate();
        Instant now = Instant.now();

        CallStarted started =
                Instancio.of(CallStarted.class)
                        .set(field(CallStarted::callId), callId)
                        .set(field(CallStarted::sequenceNumber), 0L)
                        .set(field(CallStarted::timestamp), now)
                        .set(field(CallStarted::format), AudioFormat.PCM_16KHZ_MONO)
                        .create();
        CallTerminated terminated =
                Instancio.of(CallTerminated.class)
                        .set(field(CallTerminated::callId), callId)
                        .set(field(CallTerminated::sequenceNumber), 1L)
                        .set(field(CallTerminated::timestamp), now)
                        .set(field(CallTerminated::reason), "CLIENT_HANGUP")
                        .create();

        assertThatCode(
                        () -> {
                            port.publishCallStarted(started);
                            port.publishCallTerminated(terminated);
                        })
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Rejects null CallStarted or CallTerminated event")
    void rejectsNullEvents() {
        assertThatThrownBy(() -> port.publishCallStarted(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("event cannot be null");

        assertThatThrownBy(() -> port.publishCallTerminated(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("event cannot be null");
    }
}
