package com.voicepulse.conversation.infrastructure.stt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.conversation.domain.vad.SyntheticAudioTestFactory;
import com.voicepulse.shared.model.AudioFormat;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("MultipartFormBodyBuilder Unit Tests")
class MultipartFormBodyBuilderTest {

    private final PcmToWavEncoder wavEncoder = new PcmToWavEncoder();
    private final MultipartFormBodyBuilder builder = new MultipartFormBodyBuilder();

    @Test
    @DisplayName("Builds RFC 7578 multipart/form-data payload with WAV file and metadata fields")
    void buildTranscriptionRequest_framesWavAndFormFields() {
        byte[] pcm = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 7000);
        byte[] wav = wavEncoder.encode(pcm, AudioFormat.PCM_16KHZ_MONO);

        MultipartPayload payload =
                builder.buildTranscriptionRequest(wav, "Systran/faster-whisper-small", "en");

        assertThat(payload.contentType()).startsWith("multipart/form-data; boundary=");
        String boundary =
                payload.contentType().substring("multipart/form-data; boundary=".length());

        String bodyAsAscii = new String(payload.body(), StandardCharsets.ISO_8859_1);
        assertThat(bodyAsAscii)
                .contains("--" + boundary + "\r\n")
                .contains(
                        "Content-Disposition: form-data; name=\"file\"; filename=\"utterance.wav\"")
                .contains("Content-Type: audio/wav\r\n\r\n")
                .contains(
                        "Content-Disposition: form-data; name=\"model\"\r\n\r\n"
                                + "Systran/faster-whisper-small")
                .contains("Content-Disposition: form-data; name=\"language\"\r\n\r\nen")
                .contains("Content-Disposition: form-data; name=\"response_format\"\r\n\r\njson")
                .endsWith("--" + boundary + "--\r\n");

        // Verify exact WAV payload bytes are preserved inside the body
        byte[] wavHeader = "RIFF".getBytes(StandardCharsets.US_ASCII);
        int riffIndex = indexOfBytes(payload.body(), wavHeader);
        assertThat(riffIndex).isGreaterThan(0);
        byte[] extractedWav = new byte[wav.length];
        System.arraycopy(payload.body(), riffIndex, extractedWav, 0, wav.length);
        assertThat(extractedWav).isEqualTo(wav);
    }

    @Test
    @DisplayName("Rejects invalid WAV, blank model/language, or CR/LF injection attempts")
    void buildTranscriptionRequest_rejectsInvalidInputs() {
        assertThatThrownBy(() -> builder.buildTranscriptionRequest(new byte[0], "whisper", "en"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.buildTranscriptionRequest(new byte[44], " ", "en"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.buildTranscriptionRequest(new byte[44], "whisper", " "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                builder.buildTranscriptionRequest(
                                        new byte[44], "whisper\r\nInjected: true", "en"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static int indexOfBytes(byte[] haystack, byte[] needle) {
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            boolean match = true;
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return i;
            }
        }
        return -1;
    }
}
