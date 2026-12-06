package com.voicepulse.conversation.domain.audio;

import com.voicepulse.shared.model.AudioEncoding;
import com.voicepulse.shared.model.AudioFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure domain slicer partitioning signed 16-bit Linear PCM audio byte streams into fixed-duration
 * telephony frames (default 20 ms, or 640 bytes at 16 kHz Mono).
 *
 * <p>Trailing partial frames are zero-padded to the exact frame size so downstream telephony sinks
 * receive uniform packet cadence.
 */
public class PcmFrameChunker {

    /** Standard telephony PCM packetization interval in milliseconds. */
    public static final int DEFAULT_FRAME_DURATION_MS = 20;

    /**
     * Slices raw PCM audio into fixed 20 ms frames for the specified acoustic format.
     *
     * @param pcmData raw signed 16-bit LE PCM bytes
     * @param format acoustic format describing {@code pcmData}
     * @return immutable list of fixed-size PCM frames (empty if {@code pcmData} is empty)
     */
    public List<byte[]> chunk(byte[] pcmData, AudioFormat format) {
        return chunk(pcmData, format, DEFAULT_FRAME_DURATION_MS);
    }

    /**
     * Slices raw PCM audio into fixed-duration frames for the specified acoustic format.
     *
     * @param pcmData raw signed 16-bit LE PCM bytes
     * @param format acoustic format describing {@code pcmData}
     * @param frameDurationMs target frame duration in milliseconds (must be positive)
     * @return immutable list of fixed-size PCM frames (empty if {@code pcmData} is empty)
     */
    public List<byte[]> chunk(byte[] pcmData, AudioFormat format, int frameDurationMs) {
        Objects.requireNonNull(pcmData, "pcmData cannot be null");
        Objects.requireNonNull(format, "format cannot be null");

        if (frameDurationMs <= 0) {
            throw new IllegalArgumentException(
                    "frameDurationMs must be positive: " + frameDurationMs);
        }
        if (format.encoding() != AudioEncoding.LINEAR_PCM) {
            throw new IllegalArgumentException(
                    "Unsupported audio encoding for PCM chunking: " + format.encoding());
        }
        int bytesPerSample = format.bytesPerSample();
        if (pcmData.length % bytesPerSample != 0) {
            throw new IllegalArgumentException(
                    "pcmData is not sample-aligned: length "
                            + pcmData.length
                            + " not divisible by "
                            + bytesPerSample);
        }

        int frameSizeBytes = format.frameSizeBytes(frameDurationMs);
        if (frameSizeBytes <= 0 || frameSizeBytes % bytesPerSample != 0) {
            throw new IllegalArgumentException(
                    "Computed frameSizeBytes is invalid: "
                            + frameSizeBytes
                            + " for durationMs="
                            + frameDurationMs);
        }

        if (pcmData.length == 0) {
            return List.of();
        }

        int frameCount = (pcmData.length + frameSizeBytes - 1) / frameSizeBytes;
        List<byte[]> frames = new ArrayList<>(frameCount);
        for (int offset = 0; offset < pcmData.length; offset += frameSizeBytes) {
            byte[] frame = new byte[frameSizeBytes];
            int copyLength = Math.min(frameSizeBytes, pcmData.length - offset);
            System.arraycopy(pcmData, offset, frame, 0, copyLength);
            frames.add(frame);
        }
        return List.copyOf(frames);
    }
}
