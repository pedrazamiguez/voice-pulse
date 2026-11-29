package com.voicepulse.routing.infrastructure.metrics;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast observability configuration properties for the Routing & Handoff Service.
 *
 * @param metricsRefreshInterval interval for refreshing operator presence gauges
 */
@ConfigurationProperties(prefix = "voicepulse.routing.observability")
public record RoutingObservabilityProperties(Duration metricsRefreshInterval) {

    /** Validates required observability properties at startup. */
    public RoutingObservabilityProperties {
        if (metricsRefreshInterval == null
                || metricsRefreshInterval.isZero()
                || metricsRefreshInterval.isNegative()) {
            throw new IllegalArgumentException("metricsRefreshInterval must be strictly positive");
        }
    }
}
