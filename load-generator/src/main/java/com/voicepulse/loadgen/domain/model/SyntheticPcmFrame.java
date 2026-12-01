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
}
