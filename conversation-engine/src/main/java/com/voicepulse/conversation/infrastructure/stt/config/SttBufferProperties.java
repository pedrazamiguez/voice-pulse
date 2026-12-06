package com.voicepulse.conversation.infrastructure.stt.config;

import com.voicepulse.conversation.domain.vad.SpeechUtteranceBufferConfig;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast configuration properties mapped to {@code voicepulse.conversation.stt.buffer}.
 *
 * <p>Default values are supplied exclusively via {@code ${ENV_VAR:fallback}} expressions in {@code
 * application.yml}.
 */
@ConfigurationProperties(prefix = "voicepulse.conversation.stt.buffer")
public record SttBufferProperties(
        double minSpeechEnergyThreshold,
        int minSpeechFrames,
        Duration maxUtteranceDuration,
        Duration maxInterWordSilence) {

    public SttBufferProperties {
        if (!Double.isFinite(minSpeechEnergyThreshold) || minSpeechEnergyThreshold <= 0.0) {
            throw new IllegalArgumentException(
                    "minSpeechEnergyThreshold must be finite and positive: "
                            + minSpeechEnergyThreshold);
        }
        if (minSpeechFrames < 1) {
            throw new IllegalArgumentException("minSpeechFrames must be >= 1: " + minSpeechFrames);
        }
        if (maxUtteranceDuration == null
                || maxUtteranceDuration.isZero()
                || maxUtteranceDuration.isNegative()
                || maxUtteranceDuration.toMillis() <= 0L) {
            throw new IllegalArgumentException(
                    "maxUtteranceDuration must be positive: " + maxUtteranceDuration);
        }
        if (maxInterWordSilence == null
                || maxInterWordSilence.isNegative()
                || maxInterWordSilence.compareTo(maxUtteranceDuration) > 0) {
            throw new IllegalArgumentException(
                    "maxInterWordSilence must be in [0, maxUtteranceDuration]: "
                            + maxInterWordSilence);
        }
    }

    /**
     * Converts infrastructure properties into a pure domain {@link SpeechUtteranceBufferConfig}.
     */
    public SpeechUtteranceBufferConfig toDomainConfig() {
        return new SpeechUtteranceBufferConfig(
                minSpeechEnergyThreshold,
                minSpeechFrames,
                maxUtteranceDuration.toMillis(),
                maxInterWordSilence.toMillis());
    }
}
