package com.voicepulse.gateway.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

import com.voicepulse.gateway.domain.ports.outbound.AudioPlaybackControlPort;
import com.voicepulse.shared.model.CallSessionId;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.instancio.Instancio;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("MeteringAudioPlaybackControlDecorator Unit Tests")
class MeteringAudioPlaybackControlDecoratorTest {

    @Mock private AudioPlaybackControlPort delegate;

    private SimpleMeterRegistry meterRegistry;
    private MeteringAudioPlaybackControlDecorator decorator;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        decorator = new MeteringAudioPlaybackControlDecorator(delegate, meterRegistry);
    }

    @Test
    @DisplayName("interruptPlayback delegates and records barge-in purge timer")
    void interruptPlayback_delegatesAndRecordsTimer() {
        CallSessionId sessionId = Instancio.create(CallSessionId.class);

        decorator.interruptPlayback(sessionId);

        verify(delegate).interruptPlayback(sessionId);

        Timer timer = meterRegistry.find("voicepulse_bargein_purge_seconds").timer();
        assertThat(timer).isNotNull();
        assertThat(timer.count()).isEqualTo(1L);
    }
}
