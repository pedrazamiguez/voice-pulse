package com.voicepulse.conversation.domain.audio;

import java.util.Objects;

/**
 * Pure domain PCM audio normalizer performing stereo-to-mono downmixing and linear interpolation
 * sample-rate conversion for 16-bit signed Little-Endian PCM streams.
 */
public class PcmResampler {

    private static final int BYTES_PER_MONO_SAMPLE = 2;
    private static final int BYTES_PER_STEREO_FRAME = 4;

    /**
     * Downmixes interleaved stereo 16-bit Little-Endian PCM into mono 16-bit Little-Endian PCM by
     * averaging left and right channels.
     *
     * @param stereoPcm16Le interleaved stereo 16-bit LE PCM bytes (4 bytes per sample frame)
     * @return mono 16-bit LE PCM bytes
     */
    public byte[] downmixStereoToMono(byte[] stereoPcm16Le) {
        Objects.requireNonNull(stereoPcm16Le, "stereoPcm16Le cannot be null");

        if (stereoPcm16Le.length % BYTES_PER_STEREO_FRAME != 0) {
            throw new IllegalArgumentException(
                    "stereoPcm16Le must be 4-byte stereo 16-bit aligned, length: "
                            + stereoPcm16Le.length);
        }
        if (stereoPcm16Le.length == 0) {
            return new byte[0];
        }

        int frameCount = stereoPcm16Le.length / BYTES_PER_STEREO_FRAME;
        byte[] mono = new byte[frameCount * BYTES_PER_MONO_SAMPLE];
        for (int i = 0; i < frameCount; i++) {
            int stereoOffset = i * BYTES_PER_STEREO_FRAME;
            short left = readSampleLe(stereoPcm16Le, stereoOffset);
            short right = readSampleLe(stereoPcm16Le, stereoOffset + BYTES_PER_MONO_SAMPLE);
            int mixed = clampSample((left + right) / 2);
            writeSampleLe(mono, i * BYTES_PER_MONO_SAMPLE, mixed);
        }
        return mono;
    }

    /**
     * Resamples mono 16-bit signed Little-Endian PCM from {@code sourceSampleRateHz} to {@code
     * targetSampleRateHz} using linear interpolation.
     *
     * @param sourcePcm mono 16-bit LE PCM bytes
     * @param sourceSampleRateHz source sample rate in Hz (must be positive)
     * @param targetSampleRateHz target sample rate in Hz (must be positive)
     * @return resampled mono 16-bit LE PCM bytes
     */
    public byte[] resampleMono16BitLe(
            byte[] sourcePcm, int sourceSampleRateHz, int targetSampleRateHz) {
        Objects.requireNonNull(sourcePcm, "sourcePcm cannot be null");

        if (sourceSampleRateHz <= 0) {
            throw new IllegalArgumentException(
                    "sourceSampleRateHz must be positive: " + sourceSampleRateHz);
        }
        if (targetSampleRateHz <= 0) {
            throw new IllegalArgumentException(
                    "targetSampleRateHz must be positive: " + targetSampleRateHz);
        }
        if (sourcePcm.length % BYTES_PER_MONO_SAMPLE != 0) {
            throw new IllegalArgumentException(
                    "sourcePcm must be 16-bit sample-aligned (even byte length): "
                            + sourcePcm.length);
        }
        if (sourcePcm.length == 0) {
            return new byte[0];
        }
        if (sourceSampleRateHz == targetSampleRateHz) {
            return sourcePcm.clone();
        }

        int sourceSampleCount = sourcePcm.length / BYTES_PER_MONO_SAMPLE;
        int targetSampleCount =
                Math.max(
                        1,
                        (int)
                                Math.round(
                                        (double) sourceSampleCount
                                                * targetSampleRateHz
                                                / sourceSampleRateHz));
        byte[] targetPcm = new byte[targetSampleCount * BYTES_PER_MONO_SAMPLE];

        for (int i = 0; i < targetSampleCount; i++) {
            double sourcePosition = (double) i * sourceSampleRateHz / targetSampleRateHz;
            int idx0 = (int) Math.floor(sourcePosition);
            if (idx0 >= sourceSampleCount - 1) {
                idx0 = sourceSampleCount - 1;
            }
            int idx1 = Math.min(idx0 + 1, sourceSampleCount - 1);
            double fraction = sourcePosition - idx0;

            short s0 = readSampleLe(sourcePcm, idx0 * BYTES_PER_MONO_SAMPLE);
            short s1 = readSampleLe(sourcePcm, idx1 * BYTES_PER_MONO_SAMPLE);
            int interpolated = clampSample((int) Math.round(s0 + fraction * (s1 - s0)));
            writeSampleLe(targetPcm, i * BYTES_PER_MONO_SAMPLE, interpolated);
        }
        return targetPcm;
    }

    private static short readSampleLe(byte[] pcm, int offset) {
        int low = pcm[offset] & 0xFF;
        int high = pcm[offset + 1] << 8;
        return (short) (low | high);
    }

    private static void writeSampleLe(byte[] pcm, int offset, int sample) {
        pcm[offset] = (byte) (sample & 0xFF);
        pcm[offset + 1] = (byte) ((sample >> 8) & 0xFF);
    }

    private static int clampSample(int value) {
        return Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, value));
    }
}
