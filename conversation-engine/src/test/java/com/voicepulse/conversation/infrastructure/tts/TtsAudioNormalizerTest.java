package com.voicepulse.conversation.infrastructure.tts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.conversation.domain.audio.PcmResampler;
import com.voicepulse.shared.model.AudioFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("TtsAudioNormalizer Unit Tests")
class TtsAudioNormalizerTest {

    private final TtsAudioNormalizer normalizer =
            new TtsAudioNormalizer(new WavHeaderStripper(), new PcmResampler());

    @Test
    @DisplayName("Downmixes and resamples 24 kHz stereo WAV to 16 kHz mono PCM")
    void normalize_24khzStereoWav_convertsTo16khzMonoPcm() {
        // 20 ms at 24 kHz stereo = 480 frames * 4 bytes = 1920 bytes -> 20 ms at 16 kHz mono = 640
        // bytes
        ByteBuffer pcm = ByteBuffer.allocate(480 * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 480; i++) {
            short left = (short) (2000 + i);
            short right = (short) (4000 + i);
            pcm.putShort(left).putShort(right);
        }
        byte[] wav = wrapCanonicalWav(pcm.array(), 24000, 2, 16);

        byte[] normalized = normalizer.normalize(wav, AudioFormat.PCM_16KHZ_MONO, 24000);

        assertThat(normalized).hasSize(640);
        short firstSample = ByteBuffer.wrap(normalized).order(ByteOrder.LITTLE_ENDIAN).getShort(0);
        assertThat(firstSample).isEqualTo((short) 3000);
    }

    @Test
    @DisplayName("Resamples raw 24 kHz mono PCM to 16 kHz mono PCM")
    void normalize_raw24khzMonoPcm_resamplesTo16khzMonoPcm() {
        byte[] raw24k = new byte[480 * 2];

        byte[] normalized = normalizer.normalize(raw24k, AudioFormat.PCM_16KHZ_MONO, 24000);

        assertThat(normalized).hasSize(640);
    }

    @Test
    @DisplayName("Truncates trailing odd byte on unaligned mono raw PCM")
    void normalize_oddByteRawPcm_trimsTrailingUnalignedByte() {
        byte[] raw = new byte[] {10, 0, 20, 0, 99};

        byte[] normalized = normalizer.normalize(raw, AudioFormat.PCM_16KHZ_MONO, 16000);

        assertThat(normalized).containsExactly(10, 0, 20, 0);
    }

    @Test
    @DisplayName("Empty audio returns empty byte array and invalid sample rate fails fast")
    void normalize_emptyAndInvalidInputs() {
        assertThat(normalizer.normalize(new byte[0], AudioFormat.PCM_16KHZ_MONO, 24000)).isEmpty();
        assertThatThrownBy(() -> normalizer.normalize(new byte[4], AudioFormat.PCM_16KHZ_MONO, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static byte[] wrapCanonicalWav(
            byte[] pcm, int sampleRateHz, int channels, int bitsPerSample) {
        ByteBuffer buf = ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(36 + pcm.length);
        buf.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        buf.put("fmt ".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(16);
        buf.putShort((short) 1);
        buf.putShort((short) channels);
        buf.putInt(sampleRateHz);
        buf.putInt(sampleRateHz * channels * (bitsPerSample / 8));
        buf.putShort((short) (channels * (bitsPerSample / 8)));
        buf.putShort((short) bitsPerSample);
        buf.put("data".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(pcm.length);
        buf.put(pcm);
        return buf.array();
    }
}
