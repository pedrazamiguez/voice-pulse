package com.voicepulse.gateway.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Fail-fast configuration properties controlling the outbound buffer capacity and initial map
 * sizing of human operator WebSocket audio bridges.
 */
@ConfigurationProperties(prefix = "voicepulse.gateway.bridge")
public record GatewayBridgeProperties(int outboundBufferCapacity, int initialCapacity) {

    public GatewayBridgeProperties(int outboundBufferCapacity) {
        this(outboundBufferCapacity, 256);
    }

    @ConstructorBinding
    public GatewayBridgeProperties {
        if (outboundBufferCapacity <= 0) {
            throw new IllegalArgumentException(
                    "voicepulse.gateway.bridge.outbound-buffer-capacity must be positive, got: "
                            + outboundBufferCapacity);
        }
        if (initialCapacity <= 0) {
            throw new IllegalArgumentException(
                    "voicepulse.gateway.bridge.initial-capacity must be positive, got: "
                            + initialCapacity);
        }
    }
}
