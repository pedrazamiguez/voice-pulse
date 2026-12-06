package com.voicepulse.conversation.domain.audio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("PcmResampler Pure Domain Tests")
class PcmResamplerTest {

    private final PcmResampler resampler = new PcmResampler();

    @Test
    @DisplayName("Identical sample-rate pass-through returns defensive copy")
    void resample_identicalRate_returnsDefensiveCopy() {
        byte[] source = samplesToBytes(new short[] {100, -200, 300, -400});

        byte[] resampled = resampler.resampleMono16BitLe(source, 16000, 16000);

        assertThat(resampled).isEqualTo(source).isNotSameAs(source);
    }

    @Test
    @DisplayName("Resamples 24 kHz Mono PCM down to 16 kHz Mono PCM preserving duration")
    void resample_24khzTo16khz_preservesExactFrameProportion() {
        // 20 ms at 24 kHz = 480 samples; 20 ms at 16 kHz = 320 samples (640 bytes)
        short[] samples24k = new short[480];
        for (int i = 0; i < samples24k.length; i++) {
            samples24k[i] = (short) (Math.sin(2.0 * Math.PI * 440.0 * i / 24000.0) * 12000);
        }

        byte[] resampled = resampler.resampleMono16BitLe(samplesToBytes(samples24k), 24000, 16000);

        assertThat(resampled).hasSize(640);
        short[] out = bytesToSamples(resampled);
        assertThat(out[0]).isEqualTo(samples24k[0]);
    }

    @Test
    @DisplayName("Resamples 44.1 kHz Mono PCM down to 16 kHz Mono PCM via linear interpolation")
    void resample_44100To16000_producesExpectedLength() {
        short[] samples44k = new short[4410]; // 100 ms at 44.1 kHz
        for (int i = 0; i < samples44k.length; i++) {
            samples44k[i] = (short) (i % 1000);
        }

        byte[] resampled = resampler.resampleMono16BitLe(samplesToBytes(samples44k), 44100, 16000);

        assertThat(resampled).hasSize(1600 * 2); // 100 ms at 16 kHz = 1600 samples = 3200 bytes
    }

    @Test
    @DisplayName("Downmixes stereo 16-bit LE PCM to mono by averaging left and right channels")
    void downmixStereoToMono_averagesChannels() {
        // Frame 0: (1000, 3000) -> 2000; Frame 1: (-4000, 2000) -> -1000
        byte[] stereo = samplesToBytes(new short[] {1000, 3000, -4000, 2000});

        byte[] mono = resampler.downmixStereoToMono(stereo);

        assertThat(bytesToSamples(mono)).containsExactly((short) 2000, (short) -1000);
    }

    @Test
    @DisplayName("Empty arrays return empty output for both downmix and resample")
    void emptyInputs_returnEmptyByteArray() {
        assertThat(resampler.downmixStereoToMono(new byte[0])).isEmpty();
        assertThat(resampler.resampleMono16BitLe(new byte[0], 24000, 16000)).isEmpty();
    }

    @Test
    @DisplayName("Rejects null, unaligned PCM, and non-positive sample rates")
    void invalidInputs_failFast() {
        assertThatThrownBy(() -> resampler.downmixStereoToMono(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> resampler.downmixStereoToMono(new byte[6]))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4-byte stereo");

        assertThatThrownBy(() -> resampler.resampleMono16BitLe(null, 24000, 16000))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> resampler.resampleMono16BitLe(new byte[3], 24000, 16000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("even byte length");
        assertThatThrownBy(() -> resampler.resampleMono16BitLe(new byte[4], 0, 16000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sourceSampleRateHz");
        assertThatThrownBy(() -> resampler.resampleMono16BitLe(new byte[4], 24000, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("targetSampleRateHz");
    }

    private static byte[] samplesToBytes(short[] samples) {
        ByteBuffer buffer = ByteBuffer.allocate(samples.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (short s : samples) {
            buffer.putShort(s);
        }
        return buffer.array();
    }

    private static short[] bytesToSamples(byte[] bytes) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        short[] samples = new short[bytes.length / 2];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = buffer.getShort();
        }
        return samples;
    }
}
