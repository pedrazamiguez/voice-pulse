package com.voicepulse.gateway.infrastructure.tracing;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast distributed tracing configuration properties for the Edge Gateway Service.
 *
 * @param enabled whether OpenTelemetry tracing is enabled
 * @param audioFrameSampleInterval interval (in frames) at which child frame spans are sampled
 * @param slowSpanThreshold duration threshold above which spans are tagged for tail sampling
 */
@ConfigurationProperties(prefix = "voicepulse.gateway.tracing")
public record GatewayTracingProperties(
        boolean enabled, int audioFrameSampleInterval, Duration slowSpanThreshold) {

    /** Validates tracing configuration properties at startup. */
    public GatewayTracingProperties {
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
