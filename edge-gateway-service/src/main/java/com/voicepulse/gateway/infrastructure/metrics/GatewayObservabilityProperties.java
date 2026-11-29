package com.voicepulse.gateway.infrastructure.metrics;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast observability configuration properties for the Edge Gateway Service.
 *
 * @param gatewayId logical identifier for this gateway instance used in Prometheus tags
 */
@ConfigurationProperties(prefix = "voicepulse.gateway.observability")
public record GatewayObservabilityProperties(String gatewayId) {

    /** Validates required observability properties at startup. */
    public GatewayObservabilityProperties {
        if (gatewayId == null || gatewayId.isBlank()) {
            throw new IllegalArgumentException("gatewayId must not be blank");
        }
    }
}
