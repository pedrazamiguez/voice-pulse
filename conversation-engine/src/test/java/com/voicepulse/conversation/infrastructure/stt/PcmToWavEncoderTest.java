package com.voicepulse.conversation.infrastructure.stt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.conversation.domain.vad.SyntheticAudioTestFactory;
import com.voicepulse.shared.model.AudioFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("PcmToWavEncoder Unit Tests")
class PcmToWavEncoderTest {

    private final PcmToWavEncoder encoder = new PcmToWavEncoder();

    @Test
    @DisplayName("Encodes 16 kHz Mono Linear PCM with canonical 44-byte RIFF/WAVE header")
    void encode_16khzMono_producesCanonicalWavHeader() {
        byte[] pcm = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 6000);

        byte[] wav = encoder.encode(pcm, AudioFormat.PCM_16KHZ_MONO);

        assertThat(wav).hasSize(44 + pcm.length);
        ByteBuffer buf = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);

        byte[] riff = new byte[4];
        buf.get(riff);
        assertThat(new String(riff, StandardCharsets.US_ASCII)).isEqualTo("RIFF");
        assertThat(buf.getInt()).isEqualTo(36 + pcm.length);

        byte[] wave = new byte[4];
        buf.get(wave);
        assertThat(new String(wave, StandardCharsets.US_ASCII)).isEqualTo("WAVE");

        byte[] fmt = new byte[4];
        buf.get(fmt);
        assertThat(new String(fmt, StandardCharsets.US_ASCII)).isEqualTo("fmt ");
        assertThat(buf.getInt()).isEqualTo(16); // PCM subchunk1 size
        assertThat(buf.getShort()).isEqualTo((short) 1); // PCM format = 1
        assertThat(buf.getShort()).isEqualTo((short) 1); // channels = 1
        assertThat(buf.getInt()).isEqualTo(16_000); // sample rate
        assertThat(buf.getInt()).isEqualTo(32_000); // byte rate
        assertThat(buf.getShort()).isEqualTo((short) 2); // block align
        assertThat(buf.getShort()).isEqualTo((short) 16); // bits per sample

        byte[] data = new byte[4];
        buf.get(data);
        assertThat(new String(data, StandardCharsets.US_ASCII)).isEqualTo("data");
        assertThat(buf.getInt()).isEqualTo(pcm.length);

        byte[] payload = new byte[pcm.length];
        buf.get(payload);
        assertThat(payload).isEqualTo(pcm);
    }

    @Test
    @DisplayName("Encodes 8 kHz Mono Linear PCM with matching sample rate and byte rate")
    void encode_8khzMono_producesCanonicalWavHeader() {
        byte[] pcm = SyntheticAudioTestFactory.generateSineWave(160, 8000, 440.0, (short) 4000);

        byte[] wav = encoder.encode(pcm, AudioFormat.PCM_8KHZ_MONO);

        assertThat(wav).hasSize(44 + pcm.length);
        ByteBuffer buf = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
        assertThat(buf.getInt(24)).isEqualTo(8_000);
        assertThat(buf.getInt(28)).isEqualTo(16_000);
        assertThat(buf.getShort(32)).isEqualTo((short) 2);
        assertThat(buf.getShort(34)).isEqualTo((short) 16);
        assertThat(buf.getInt(40)).isEqualTo(pcm.length);
    }

    @Test
    @DisplayName("Rejects empty, null, and non-sample-aligned PCM buffers")
    void encode_rejectsInvalidInputs() {
        assertThatThrownBy(() -> encoder.encode(null, AudioFormat.PCM_16KHZ_MONO))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> encoder.encode(new byte[640], null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> encoder.encode(new byte[0], AudioFormat.PCM_16KHZ_MONO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("non-empty");
        assertThatThrownBy(() -> encoder.encode(new byte[3], AudioFormat.PCM_16KHZ_MONO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sample-aligned");
    }
}
