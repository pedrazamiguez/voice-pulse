package com.voicepulse.conversation.infrastructure.tts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.conversation.domain.vad.VoiceActivityDetector;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("MockTtsAdapter Unit Tests")
class MockTtsAdapterTest {

    private final MockTtsAdapter adapter = new MockTtsAdapter();

    @Test
    @DisplayName(
            "Synthesizes deterministic non-silent 16-bit LE PCM aligned to 640-byte 20 ms frames")
    void synthesize_validText_returnsDeterministic640ByteMultiples() {
        CallId callId = CallId.generate();
        String prompt = "Welcome to the Airline Disruption Hotline.";

        byte[] first = adapter.synthesize(callId, prompt, AudioFormat.PCM_16KHZ_MONO);
        byte[] second = adapter.synthesize(callId, prompt, AudioFormat.PCM_16KHZ_MONO);

        assertThat(first).isNotEmpty();
        assertThat(first.length % 640).isZero();
        assertThat(first).isEqualTo(second);

        VoiceActivityDetector vad = new VoiceActivityDetector();
        assertThat(vad.isSpeech(first)).isTrue();
    }

    @Test
    @DisplayName("Returns empty byte array for blank text and validates non-null parameters")
    void synthesize_blankTextAndNulls() {
        CallId callId = CallId.generate();

        assertThat(adapter.synthesize(callId, "   ", AudioFormat.PCM_16KHZ_MONO)).isEmpty();
        assertThatThrownBy(() -> adapter.synthesize(null, "hi", AudioFormat.PCM_16KHZ_MONO))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> adapter.synthesize(callId, null, AudioFormat.PCM_16KHZ_MONO))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> adapter.synthesize(callId, "hi", null))
                .isInstanceOf(NullPointerException.class);
    }
}
