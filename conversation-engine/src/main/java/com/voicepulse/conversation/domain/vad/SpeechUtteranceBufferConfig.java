package com.voicepulse.conversation.domain.vad;

/**
 * Pure domain immutable configuration record defining noise-gate energy threshold, onset
 * confirmation frame count, maximum utterance duration cap, and inter-word silence tolerance.
 */
public record SpeechUtteranceBufferConfig(
        double minSpeechEnergyThreshold,
        int minSpeechFrames,
        long maxUtteranceDurationMs,
        long maxInterWordSilenceMs) {

    /** Returns standard default configuration aligned with RFC-0001 telephony VAD invariants. */
    public static SpeechUtteranceBufferConfig defaultConfig() {
        return new SpeechUtteranceBufferConfig(500.0, 2, 15_000L, 500L);
    }

    public SpeechUtteranceBufferConfig {
        if (!Double.isFinite(minSpeechEnergyThreshold) || minSpeechEnergyThreshold <= 0.0) {
            throw new IllegalArgumentException(
                    "minSpeechEnergyThreshold must be finite and positive: "
                            + minSpeechEnergyThreshold);
        }
        if (minSpeechFrames < 1) {
            throw new IllegalArgumentException("minSpeechFrames must be >= 1: " + minSpeechFrames);
        }
        if (maxUtteranceDurationMs <= 0L) {
            throw new IllegalArgumentException(
                    "maxUtteranceDurationMs must be positive: " + maxUtteranceDurationMs);
        }
        if (maxInterWordSilenceMs < 0L || maxInterWordSilenceMs > maxUtteranceDurationMs) {
            throw new IllegalArgumentException(
                    "maxInterWordSilenceMs must be in [0, maxUtteranceDurationMs]: "
                            + maxInterWordSilenceMs);
        }
    }
}
