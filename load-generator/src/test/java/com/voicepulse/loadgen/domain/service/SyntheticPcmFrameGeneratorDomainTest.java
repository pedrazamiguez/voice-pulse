package com.voicepulse.loadgen.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.loadgen.domain.model.AudioFrameSchedule;
import com.voicepulse.loadgen.domain.model.PcmFrameKind;
import com.voicepulse.loadgen.domain.model.SyntheticPcmFrame;
import com.voicepulse.shared.model.AudioFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SyntheticPcmFrameGenerator Domain Tests")
class SyntheticPcmFrameGeneratorDomainTest {

    private final SyntheticPcmFrameGenerator generator = new SyntheticPcmFrameGenerator();

    @Test
    @DisplayName("Generates deterministic 640-byte SPEECH_BURST with RMS >= 500.0")
    void generatesSpeechBurstAboveVadThreshold() {
        SyntheticPcmFrame first =
                generator.generateFrame(PcmFrameKind.SPEECH_BURST, AudioFormat.PCM_16KHZ_MONO, 20);
        SyntheticPcmFrame second =
                generator.generateFrame(PcmFrameKind.SPEECH_BURST, AudioFormat.PCM_16KHZ_MONO, 20);

        assertThat(first.pcmBytes()).hasSize(640);
        assertThat(first.pcmBytes()).isEqualTo(second.pcmBytes());

        double rms = computePcm16LeRms(first.pcmBytes());
        assertThat(rms).isBetween(2500.0, 3100.0);
    }

    @Test
    @DisplayName("Generates deterministic 640-byte SILENCE_FLOOR with RMS <= 100.0")
    void generatesSilenceFloorBelowVadCeiling() {
        SyntheticPcmFrame silence =
                generator.generateFrame(PcmFrameKind.SILENCE_FLOOR, AudioFormat.PCM_16KHZ_MONO, 20);

        assertThat(silence.pcmBytes()).hasSize(640);
        double rms = computePcm16LeRms(silence.pcmBytes());
        assertThat(rms).isLessThan(30.0);
    }

    @Test
    @DisplayName("Alternates SPEECH_BURST and SILENCE_FLOOR across AudioFrameSchedule")
    void alternatesFrameKindsAcrossSchedule() {
        AudioFrameSchedule schedule = new AudioFrameSchedule(50, 30);

        assertThat(generator.selectFrameKind(0L, schedule)).isEqualTo(PcmFrameKind.SPEECH_BURST);
        assertThat(generator.selectFrameKind(49L, schedule)).isEqualTo(PcmFrameKind.SPEECH_BURST);
        assertThat(generator.selectFrameKind(50L, schedule)).isEqualTo(PcmFrameKind.SILENCE_FLOOR);
        assertThat(generator.selectFrameKind(79L, schedule)).isEqualTo(PcmFrameKind.SILENCE_FLOOR);
        assertThat(generator.selectFrameKind(80L, schedule)).isEqualTo(PcmFrameKind.SPEECH_BURST);
    }

    @Test
    @DisplayName("Rejects invalid duration or negative sequence numbers")
    void rejectsInvalidArguments() {
        AudioFrameSchedule schedule = new AudioFrameSchedule(10, 5);

        assertThatThrownBy(
                        () ->
                                generator.generateFrame(
                                        PcmFrameKind.SPEECH_BURST, AudioFormat.PCM_16KHZ_MONO, 0))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> generator.selectFrameKind(-1L, schedule))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private double computePcm16LeRms(byte[] pcm) {
        int sampleCount = pcm.length / 2;
        double sumSquares = 0.0;
        for (int i = 0; i < sampleCount; i++) {
            int low = pcm[i * 2] & 0xFF;
            int high = pcm[i * 2 + 1];
            short sample = (short) ((high << 8) | low);
            sumSquares += (double) sample * sample;
        }
        return Math.sqrt(sumSquares / sampleCount);
    }
}
