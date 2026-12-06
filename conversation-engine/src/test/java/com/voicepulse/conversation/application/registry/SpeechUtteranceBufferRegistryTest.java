package com.voicepulse.conversation.application.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.conversation.domain.vad.BufferedUtterance;
import com.voicepulse.conversation.domain.vad.SpeechUtteranceBufferConfig;
import com.voicepulse.conversation.domain.vad.SyntheticAudioTestFactory;
import com.voicepulse.conversation.domain.vad.VadEvaluationResult;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SpeechUtteranceBufferRegistry Unit Tests")
class SpeechUtteranceBufferRegistryTest {

    private SpeechUtteranceBufferRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new SpeechUtteranceBufferRegistry(SpeechUtteranceBufferConfig.defaultConfig());
    }

    @Test
    @DisplayName("Maintains isolated utterance buffers per CallId")
    void recordFrameAndDrain_isolatesBuffersPerCallId() {
        CallId call1 = CallId.generate();
        CallId call2 = CallId.generate();
        byte[] speech1 = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 6000);
        byte[] speech2 = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 9000);
        VadEvaluationResult vad1 = new VadEvaluationResult(1500.0, 0.7, true, 0L, false);
        VadEvaluationResult vad2 = new VadEvaluationResult(2800.0, 0.95, true, 0L, false);

        registry.recordFrame(call1, speech1, AudioFormat.PCM_16KHZ_MONO, vad1);
        registry.recordFrame(call1, speech1, AudioFormat.PCM_16KHZ_MONO, vad1);

        registry.recordFrame(call2, speech2, AudioFormat.PCM_16KHZ_MONO, vad2);
        registry.recordFrame(call2, speech2, AudioFormat.PCM_16KHZ_MONO, vad2);
        registry.recordFrame(call2, speech2, AudioFormat.PCM_16KHZ_MONO, vad2);

        assertThat(registry.activeBufferCount()).isEqualTo(2);

        Optional<BufferedUtterance> drained1 = registry.drainUtterance(call1);
        Optional<BufferedUtterance> drained2 = registry.drainUtterance(call2);

        assertThat(drained1).isPresent();
        assertThat(drained1.get().speechFrameCount()).isEqualTo(2);
        assertThat(drained1.get().peakRmsEnergy()).isEqualTo(1500.0);

        assertThat(drained2).isPresent();
        assertThat(drained2.get().speechFrameCount()).isEqualTo(3);
        assertThat(drained2.get().peakRmsEnergy()).isEqualTo(2800.0);
    }

    @Test
    @DisplayName("clear resets buffered frames without evicting buffer entry")
    void clear_resetsFramesWithoutEviction() {
        CallId callId = CallId.generate();
        byte[] speech = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 7000);
        VadEvaluationResult vad = new VadEvaluationResult(2000.0, 0.8, true, 0L, false);

        registry.recordFrame(callId, speech, AudioFormat.PCM_16KHZ_MONO, vad);
        registry.recordFrame(callId, speech, AudioFormat.PCM_16KHZ_MONO, vad);
        assertThat(registry.activeBufferCount()).isEqualTo(1);

        registry.clear(callId);

        assertThat(registry.activeBufferCount()).isEqualTo(1);
        assertThat(registry.drainUtterance(callId)).isEmpty();
    }

    @Test
    @DisplayName("remove clears and evicts buffer entry cleanly")
    void remove_clearsAndEvictsBuffer() {
        CallId callId = CallId.generate();
        byte[] speech = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 7000);
        VadEvaluationResult vad = new VadEvaluationResult(2000.0, 0.8, true, 0L, false);

        registry.recordFrame(callId, speech, AudioFormat.PCM_16KHZ_MONO, vad);
        registry.recordFrame(callId, speech, AudioFormat.PCM_16KHZ_MONO, vad);
        assertThat(registry.activeBufferCount()).isEqualTo(1);

        registry.remove(callId);

        assertThat(registry.activeBufferCount()).isZero();
        assertThat(registry.drainUtterance(callId)).isEmpty();
    }

    @Test
    @DisplayName("Rejects null arguments fail-fast")
    void methods_rejectNullArguments() {
        CallId callId = CallId.generate();
        byte[] frame = SyntheticAudioTestFactory.generateSilenceFrame();
        VadEvaluationResult vad = new VadEvaluationResult(0.0, 0.0, false, 0L, false);

        assertThatThrownBy(() -> registry.recordFrame(null, frame, AudioFormat.PCM_16KHZ_MONO, vad))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.drainUtterance(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.clear(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.remove(null)).isInstanceOf(NullPointerException.class);
    }
}
