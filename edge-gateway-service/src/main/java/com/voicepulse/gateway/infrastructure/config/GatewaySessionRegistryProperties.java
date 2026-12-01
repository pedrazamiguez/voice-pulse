package com.voicepulse.gateway.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast configuration properties for {@code voicepulse.gateway.session-registry} controlling
 * pre-sized concurrent hash map capacity and per-session outbound WebSocket queue depth.
 */
@ConfigurationProperties(prefix = "voicepulse.gateway.session-registry")
public record GatewaySessionRegistryProperties(int outboundBufferCapacity, int initialCapacity) {

    public GatewaySessionRegistryProperties {
        if (outboundBufferCapacity <= 0) {
            throw new IllegalArgumentException(
                    "outboundBufferCapacity must be positive, got: " + outboundBufferCapacity);
        }
        if (initialCapacity <= 0) {
            throw new IllegalArgumentException(
                    "initialCapacity must be positive, got: " + initialCapacity);
        }
    }
}
