package com.voicepulse.conversation.domain.vad;

/**
 * Pure domain immutable configuration record governing caller barge-in gating during active bot
 * turns.
 *
 * <p>Enforces an initial greeting grace period to suppress microphone-activation and AGC
 * transients, a sustained consecutive speech frame threshold to reject isolated clicks/pops, and a
 * minimum RMS energy floor.
 */
public record BargeInGateConfig(
        long greetingGracePeriodMs, int minConsecutiveSpeechFrames, double minEnergyThreshold) {

    /**
     * Returns standard default configuration aligned with live Web Audio telephony stabilization
     * (2500 ms greeting grace period, 5 consecutive speech frames = 100 ms, 500.0 RMS floor).
     */
    public static BargeInGateConfig defaultConfig() {
        return new BargeInGateConfig(2500L, 5, 500.0);
    }

    public BargeInGateConfig {
        if (greetingGracePeriodMs < 0L) {
            throw new IllegalArgumentException(
                    "greetingGracePeriodMs cannot be negative: " + greetingGracePeriodMs);
        }
        if (minConsecutiveSpeechFrames < 1) {
            throw new IllegalArgumentException(
                    "minConsecutiveSpeechFrames must be >= 1: " + minConsecutiveSpeechFrames);
        }
        if (!Double.isFinite(minEnergyThreshold) || minEnergyThreshold <= 0.0) {
            throw new IllegalArgumentException(
                    "minEnergyThreshold must be finite and positive: " + minEnergyThreshold);
        }
    }
}
