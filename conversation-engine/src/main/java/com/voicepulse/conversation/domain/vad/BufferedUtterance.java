package com.voicepulse.conversation.domain.vad;

import com.voicepulse.shared.model.AudioFormat;
import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable pure domain value record representing a bounded, confirmed caller speech utterance
 * drained on a VAD turn boundary.
 */
public record BufferedUtterance(
        byte[] pcmData,
        AudioFormat format,
        int speechFrameCount,
        double peakRmsEnergy,
        boolean truncated) {

    public BufferedUtterance {
        Objects.requireNonNull(pcmData, "pcmData cannot be null");
        Objects.requireNonNull(format, "format cannot be null");

        if (pcmData.length == 0) {
            throw new IllegalArgumentException("pcmData must be non-empty");
        }
        if (pcmData.length % format.bytesPerSample() != 0) {
            throw new IllegalArgumentException(
                    "pcmData is not sample-aligned: length "
                            + pcmData.length
                            + " not divisible by "
                            + format.bytesPerSample());
        }
        if (speechFrameCount < 1) {
            throw new IllegalArgumentException(
                    "speechFrameCount must be >= 1: " + speechFrameCount);
        }
        if (!Double.isFinite(peakRmsEnergy) || peakRmsEnergy < 0.0) {
            throw new IllegalArgumentException(
                    "peakRmsEnergy must be finite and non-negative: " + peakRmsEnergy);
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
        if (!(o instanceof BufferedUtterance that)) {
            return false;
        }
        return speechFrameCount == that.speechFrameCount
                && Double.compare(peakRmsEnergy, that.peakRmsEnergy) == 0
                && truncated == that.truncated
                && Arrays.equals(pcmData, that.pcmData)
                && Objects.equals(format, that.format);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(format, speechFrameCount, peakRmsEnergy, truncated);
        result = 31 * result + Arrays.hashCode(pcmData);
        return result;
    }

    @Override
    public String toString() {
        return "BufferedUtterance[pcmBytes="
                + pcmData.length
                + ", format="
                + format
                + ", speechFrameCount="
                + speechFrameCount
                + ", peakRmsEnergy="
                + peakRmsEnergy
                + ", truncated="
                + truncated
                + "]";
    }
}
