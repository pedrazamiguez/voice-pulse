package com.voicepulse.conversation.infrastructure.ai.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast configuration properties for synthetic mock LLM inference latency and VAD turn-boundary
 * triggering bound to {@code voicepulse.conversation.ai.mock}.
 */
@ConfigurationProperties(prefix = "voicepulse.conversation.ai.mock")
public record MockAiLatencyProperties(
        Duration minLatency, Duration maxLatency, boolean triggerOnVadTurnBoundary) {

    public MockAiLatencyProperties {
        if (minLatency == null || minLatency.isNegative()) {
            throw new IllegalArgumentException("minLatency must be non-negative: " + minLatency);
        }
        if (maxLatency == null || maxLatency.isNegative()) {
            throw new IllegalArgumentException("maxLatency must be non-negative: " + maxLatency);
        }
        if (maxLatency.compareTo(minLatency) < 0) {
            throw new IllegalArgumentException(
                    "maxLatency (" + maxLatency + ") must be >= minLatency (" + minLatency + ")");
        }
    }
}
