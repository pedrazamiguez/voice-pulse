package com.voicepulse.conversation.infrastructure.config;

import com.voicepulse.conversation.domain.vad.BargeInGateConfig;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast configuration properties mapped to {@code voicepulse.conversation.barge-in}.
 *
 * <p>Default values are supplied exclusively via {@code ${ENV_VAR:fallback}} expressions in {@code
 * application.yml}.
 */
@ConfigurationProperties(prefix = "voicepulse.conversation.barge-in")
public record BargeInGateProperties(
        Duration greetingGracePeriod, int minConsecutiveSpeechFrames, double minEnergyThreshold) {

    public BargeInGateProperties {
        if (greetingGracePeriod == null || greetingGracePeriod.isNegative()) {
            throw new IllegalArgumentException(
                    "greetingGracePeriod must be non-null and non-negative: "
                            + greetingGracePeriod);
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

    /** Converts infrastructure properties into a pure domain {@link BargeInGateConfig}. */
    public BargeInGateConfig toDomainConfig() {
        return new BargeInGateConfig(
                greetingGracePeriod.toMillis(), minConsecutiveSpeechFrames, minEnergyThreshold);
    }
}
