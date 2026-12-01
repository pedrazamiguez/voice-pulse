package com.voicepulse.routing.infrastructure.tracing;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast distributed tracing configuration properties for Routing & Handoff Service.
 *
 * @param enabled whether OpenTelemetry tracing is enabled
 * @param slowSpanThreshold duration threshold above which spans are tagged for tail sampling
 */
@ConfigurationProperties(prefix = "voicepulse.routing.tracing")
public record RoutingTracingProperties(boolean enabled, Duration slowSpanThreshold) {

    /** Validates tracing configuration properties at startup. */
    public RoutingTracingProperties {
        if (slowSpanThreshold == null
                || slowSpanThreshold.isZero()
                || slowSpanThreshold.isNegative()) {
            throw new IllegalArgumentException(
                    "slowSpanThreshold must be positive, got: " + slowSpanThreshold);
        }
    }
}
