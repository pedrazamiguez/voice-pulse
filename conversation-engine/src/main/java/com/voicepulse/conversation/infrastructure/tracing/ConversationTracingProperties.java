package com.voicepulse.conversation.infrastructure.tracing;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast distributed tracing configuration properties for Conversation Engine.
 *
 * @param enabled whether OpenTelemetry tracing is enabled
 * @param audioFrameSampleInterval interval (in frames) for audio worker span sampling
 * @param slowSpanThreshold duration threshold above which spans are tagged for tail sampling
 */
@ConfigurationProperties(prefix = "voicepulse.conversation.tracing")
public record ConversationTracingProperties(
        boolean enabled, int audioFrameSampleInterval, Duration slowSpanThreshold) {

    /** Validates tracing configuration properties at startup. */
    public ConversationTracingProperties {
        if (audioFrameSampleInterval <= 0) {
            throw new IllegalArgumentException(
                    "audioFrameSampleInterval must be positive, got: " + audioFrameSampleInterval);
        }
        if (slowSpanThreshold == null
                || slowSpanThreshold.isZero()
                || slowSpanThreshold.isNegative()) {
            throw new IllegalArgumentException(
                    "slowSpanThreshold must be positive, got: " + slowSpanThreshold);
        }
    }
}
