package com.voicepulse.conversation.domain.audio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.shared.model.AudioEncoding;
import com.voicepulse.shared.model.AudioFormat;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("PcmFrameChunker Pure Domain Tests")
class PcmFrameChunkerTest {

    private final PcmFrameChunker chunker = new PcmFrameChunker();

    @Test
    @DisplayName("Slices exact 16 kHz Mono PCM into 640-byte 20 ms frames without padding")
    void chunk_16khzExactMultiple_produces640ByteFrames() {
        byte[] pcm = new byte[640 * 3];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = (byte) ((i % 120) + 1);
        }

        List<byte[]> frames = chunker.chunk(pcm, AudioFormat.PCM_16KHZ_MONO);

        assertThat(frames).hasSize(3);
        assertThat(frames).allSatisfy(frame -> assertThat(frame).hasSize(640));
        assertThat(frames.get(0)[0]).isEqualTo(pcm[0]);
        assertThat(frames.get(2)[639]).isEqualTo(pcm[pcm.length - 1]);
    }

    @Test
    @DisplayName("Slices 8 kHz Mono PCM into 320-byte 20 ms frames")
    void chunk_8khzExactMultiple_produces320ByteFrames() {
        byte[] pcm = new byte[320 * 2];

        List<byte[]> frames = chunker.chunk(pcm, AudioFormat.PCM_8KHZ_MONO);

        assertThat(frames).hasSize(2);
        assertThat(frames).allSatisfy(frame -> assertThat(frame).hasSize(320));
    }

    @Test
    @DisplayName("Zero-pads trailing partial frame to exact 640-byte boundary")
    void chunk_trailingPartialFrame_zeroPadsRemainder() {
        byte[] pcm = new byte[640 + 100];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = 0x2A;
        }

        List<byte[]> frames = chunker.chunk(pcm, AudioFormat.PCM_16KHZ_MONO);

        assertThat(frames).hasSize(2);
        assertThat(frames.get(0)).hasSize(640);
        assertThat(frames.get(1)).hasSize(640);
        for (int i = 0; i < 100; i++) {
            assertThat(frames.get(1)[i]).isEqualTo((byte) 0x2A);
        }
        for (int i = 100; i < 640; i++) {
            assertThat(frames.get(1)[i]).isZero();
        }
    }

    @Test
    @DisplayName("Empty PCM input returns empty frame list")
    void chunk_emptyInput_returnsEmptyList() {
        assertThat(chunker.chunk(new byte[0], AudioFormat.PCM_16KHZ_MONO)).isEmpty();
    }

    @Test
    @DisplayName("Rejects odd-byte unaligned PCM, non-positive duration, and zero-byte frame size")
    void chunk_invalidInputs_throwsIllegalArgumentOrNullPointer() {
        assertThatThrownBy(() -> chunker.chunk(null, AudioFormat.PCM_16KHZ_MONO))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> chunker.chunk(new byte[640], null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> chunker.chunk(new byte[3], AudioFormat.PCM_16KHZ_MONO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sample-aligned");
        assertThatThrownBy(() -> chunker.chunk(new byte[640], AudioFormat.PCM_16KHZ_MONO, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("frameDurationMs");
        assertThatThrownBy(() -> chunker.chunk(new byte[640], AudioFormat.PCM_16KHZ_MONO, -20))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("frameDurationMs");

        AudioFormat lowRateFormat = new AudioFormat(100, 16, 1, AudioEncoding.LINEAR_PCM);
        assertThatThrownBy(() -> chunker.chunk(new byte[640], lowRateFormat, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("frameSizeBytes");
    }
}
