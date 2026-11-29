package com.voicepulse.gateway.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

import com.voicepulse.gateway.domain.ports.outbound.AudioFramePublisherPort;
import com.voicepulse.shared.model.AudioChunk;
import com.voicepulse.shared.model.CallId;
import io.micrometer.core.instrument.Counter;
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
@DisplayName("MeteringAudioPublisherDecorator Unit Tests")
class MeteringAudioPublisherDecoratorTest {

    @Mock private AudioFramePublisherPort delegate;

    private SimpleMeterRegistry meterRegistry;
    private MeteringAudioPublisherDecorator decorator;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        decorator = new MeteringAudioPublisherDecorator(delegate, meterRegistry);
    }

    @Test
    @DisplayName("publishAudioFrame delegates and records counter and latency timer")
    void publishAudioFrame_delegatesAndRecordsMetrics() {
        CallId callId = Instancio.create(CallId.class);
        byte[] payload = new byte[] {1, 2, 3, 4};

        decorator.publishAudioFrame(callId, 7L, payload);

        verify(delegate).publishAudioFrame(callId, 7L, payload);

        Counter counter =
                meterRegistry
                        .find("voicepulse_audio_frames_ingested_total")
                        .tag("codec", "pcm_16k")
                        .counter();
        assertThat(counter).isNotNull();
        assertThat(counter.count()).isEqualTo(1.0);

        Timer timer = meterRegistry.find("voicepulse_audio_publisher_dispatch_seconds").timer();
        assertThat(timer).isNotNull();
        assertThat(timer.count()).isEqualTo(1L);
    }

    @Test
    @DisplayName("publishAudioChunk delegates and records counter and latency timer")
    void publishAudioChunk_delegatesAndRecordsMetrics() {
        AudioChunk chunk = Instancio.create(AudioChunk.class);

        decorator.publishAudioChunk(chunk);

        verify(delegate).publishAudioChunk(chunk);

        Counter counter =
                meterRegistry
                        .find("voicepulse_audio_frames_ingested_total")
                        .tag("codec", "pcm_16k")
                        .counter();
        assertThat(counter).isNotNull();
        assertThat(counter.count()).isEqualTo(1.0);

        Timer timer = meterRegistry.find("voicepulse_audio_publisher_dispatch_seconds").timer();
        assertThat(timer).isNotNull();
        assertThat(timer.count()).isEqualTo(1L);
    }
}
