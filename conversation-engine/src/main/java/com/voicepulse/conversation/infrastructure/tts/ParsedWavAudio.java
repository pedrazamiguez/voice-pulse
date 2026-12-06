package com.voicepulse.conversation.infrastructure.tts;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable representation of raw PCM audio bytes and acoustic format metadata extracted from a
 * RIFF/WAVE container.
 */
public record ParsedWavAudio(byte[] pcmData, int sampleRateHz, int channels, int bitsPerSample) {

    public ParsedWavAudio {
        Objects.requireNonNull(pcmData, "pcmData cannot be null");
        if (sampleRateHz <= 0) {
            throw new IllegalArgumentException("sampleRateHz must be positive: " + sampleRateHz);
        }
        if (channels <= 0) {
            throw new IllegalArgumentException("channels must be positive: " + channels);
        }
        if (bitsPerSample <= 0) {
            throw new IllegalArgumentException("bitsPerSample must be positive: " + bitsPerSample);
        }
        pcmData = pcmData.clone();
    }

    @Override
    public byte[] pcmData() {
        return pcmData.clone();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ParsedWavAudio that)) {
            return false;
        }
        return sampleRateHz == that.sampleRateHz
                && channels == that.channels
                && bitsPerSample == that.bitsPerSample
                && Arrays.equals(pcmData, that.pcmData);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(sampleRateHz, channels, bitsPerSample);
        result = 31 * result + Arrays.hashCode(pcmData);
        return result;
    }

    @Override
    public String toString() {
        return "ParsedWavAudio[pcmBytes="
                + pcmData.length
                + ", sampleRateHz="
                + sampleRateHz
                + ", channels="
                + channels
                + ", bitsPerSample="
                + bitsPerSample
                + "]";
    }
}
