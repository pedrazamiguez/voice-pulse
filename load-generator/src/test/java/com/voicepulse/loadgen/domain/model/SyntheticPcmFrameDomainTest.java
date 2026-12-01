package com.voicepulse.loadgen.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.shared.model.AudioFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SyntheticPcmFrame Domain Tests")
class SyntheticPcmFrameDomainTest {

    @Test
    @DisplayName("Accepts exact 640-byte frame for 20 ms 16 kHz mono PCM and clones defensively")
    void acceptsAlignedFrameAndClonesDefensively() {
        byte[] source = new byte[640];
        source[0] = 42;
        source[639] = -7;

        SyntheticPcmFrame frame =
                new SyntheticPcmFrame(
                        PcmFrameKind.SPEECH_BURST, AudioFormat.PCM_16KHZ_MONO, 20, source);

        source[0] = 99;
        assertThat(frame.pcmBytes()).hasSize(640);
        assertThat(frame.pcmBytes()[0]).isEqualTo((byte) 42);

        byte[] readCopy = frame.pcmBytes();
        readCopy[639] = 0;
        assertThat(frame.pcmBytes()[639]).isEqualTo((byte) -7);

        byte[] equalBytes = new byte[640];
        equalBytes[0] = 42;
        equalBytes[639] = -7;
        SyntheticPcmFrame equalFrame =
                new SyntheticPcmFrame(
                        PcmFrameKind.SPEECH_BURST, AudioFormat.PCM_16KHZ_MONO, 20, equalBytes);
        SyntheticPcmFrame differentFrame =
                new SyntheticPcmFrame(
                        PcmFrameKind.SILENCE_FLOOR, AudioFormat.PCM_16KHZ_MONO, 20, equalBytes);

        assertThat(frame).isEqualTo(equalFrame).hasSameHashCodeAs(equalFrame);
        assertThat(frame).isNotEqualTo(differentFrame);
        assertThat(frame.equals("not-a-frame")).isFalse();
        assertThat(frame.toString()).contains("SPEECH_BURST", "durationMs=20");
    }

    @Test
    @DisplayName("Rejects unaligned, empty, or oversized PCM payloads")
    void rejectsInvalidFrameLengths() {
        assertThatThrownBy(
                        () ->
                                new SyntheticPcmFrame(
                                        PcmFrameKind.SILENCE_FLOOR,
                                        AudioFormat.PCM_16KHZ_MONO,
                                        20,
                                        new byte[0]))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(
                        () ->
                                new SyntheticPcmFrame(
                                        PcmFrameKind.SPEECH_BURST,
                                        AudioFormat.PCM_16KHZ_MONO,
                                        20,
                                        new byte[638]))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(
                        () ->
                                new SyntheticPcmFrame(
                                        PcmFrameKind.SPEECH_BURST,
                                        AudioFormat.PCM_16KHZ_MONO,
                                        20,
                                        new byte[642]))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(
                        () ->
                                new SyntheticPcmFrame(
                                        PcmFrameKind.SPEECH_BURST,
                                        AudioFormat.PCM_16KHZ_MONO,
                                        0,
                                        new byte[640]))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
