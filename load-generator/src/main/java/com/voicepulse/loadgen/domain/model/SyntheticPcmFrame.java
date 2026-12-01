package com.voicepulse.loadgen.domain.model;

import com.voicepulse.shared.model.AudioFormat;
import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable synthetic PCM audio frame aligned to the exact byte length of the target format and
 * duration.
 */
public record SyntheticPcmFrame(
        PcmFrameKind kind, AudioFormat format, int durationMs, byte[] pcmBytes) {

    public SyntheticPcmFrame {
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(format, "format must not be null");
        if (durationMs <= 0) {
            throw new IllegalArgumentException("durationMs must be positive: " + durationMs);
        }
        Objects.requireNonNull(pcmBytes, "pcmBytes must not be null");
        int expectedBytes = format.frameSizeBytes(durationMs);
        if (pcmBytes.length != expectedBytes) {
            throw new IllegalArgumentException(
                    "pcmBytes length ("
                            + pcmBytes.length
                            + ") must match expected frame size ("
                            + expectedBytes
                            + ")");
        }
        pcmBytes = Arrays.copyOf(pcmBytes, pcmBytes.length);
    }

    @Override
    public byte[] pcmBytes() {
        return Arrays.copyOf(pcmBytes, pcmBytes.length);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SyntheticPcmFrame that)) {
            return false;
        }
        return durationMs == that.durationMs
                && kind == that.kind
                && format.equals(that.format)
                && Arrays.equals(pcmBytes, that.pcmBytes);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(kind, format, durationMs);
        return 31 * result + Arrays.hashCode(pcmBytes);
    }

    @Override
    public String toString() {
        return "SyntheticPcmFrame[kind="
                + kind
                + ", format="
                + format
                + ", durationMs="
                + durationMs
                + ", pcmBytes="
                + Arrays.toString(pcmBytes)
                + "]";
    }
}
