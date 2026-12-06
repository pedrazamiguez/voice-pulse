package com.voicepulse.conversation.infrastructure.stt;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.conversation.domain.vad.SyntheticAudioTestFactory;
import com.voicepulse.conversation.infrastructure.stt.config.SttClientProperties;
import com.voicepulse.conversation.infrastructure.stt.config.SttProcessingMode;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("MockSttAdapter Unit Tests")
class MockSttAdapterTest {

    @Test
    @DisplayName("Returns empty when mock-transcript is blank (default)")
    void transcribe_blankTranscript_returnsEmpty() {
        SttClientProperties properties =
                new SttClientProperties(
                        SttProcessingMode.MOCK,
                        "http://localhost:8000/v1/audio/transcriptions",
                        "Systran/faster-whisper-small",
                        "en",
                        Duration.ofSeconds(5),
                        "",
                        "   ");
        MockSttAdapter adapter = new MockSttAdapter(properties);
        byte[] speech = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 8000);

        assertThat(adapter.transcribe(CallId.generate(), speech, AudioFormat.PCM_16KHZ_MONO))
                .isEmpty();
    }

    @Test
    @DisplayName("Returns empty for silent PCM even when mock-transcript is configured")
    void transcribe_silentAudio_returnsEmpty() {
        SttClientProperties properties =
                new SttClientProperties(
                        SttProcessingMode.MOCK,
                        "http://localhost:8000/v1/audio/transcriptions",
                        "Systran/faster-whisper-small",
                        "en",
                        Duration.ofSeconds(5),
                        "",
                        "Alpha 8 Foxtrot 9 Xray 2");
        MockSttAdapter adapter = new MockSttAdapter(properties);
        byte[] silence = SyntheticAudioTestFactory.generateSilenceFrame();

        assertThat(adapter.transcribe(CallId.generate(), silence, AudioFormat.PCM_16KHZ_MONO))
                .isEmpty();
    }

    @Test
    @DisplayName("Returns configured transcript deterministically for active speech PCM")
    void transcribe_activeSpeechWithConfiguredTranscript_returnsTranscript() {
        SttClientProperties properties =
                new SttClientProperties(
                        SttProcessingMode.MOCK,
                        "http://localhost:8000/v1/audio/transcriptions",
                        "Systran/faster-whisper-small",
                        "en",
                        Duration.ofSeconds(5),
                        "",
                        "Alpha 8 Foxtrot 9 Xray 2");
        MockSttAdapter adapter = new MockSttAdapter(properties);
        byte[] speech = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 8000);

        assertThat(adapter.transcribe(CallId.generate(), speech, AudioFormat.PCM_16KHZ_MONO))
                .contains("Alpha 8 Foxtrot 9 Xray 2");
    }
}
