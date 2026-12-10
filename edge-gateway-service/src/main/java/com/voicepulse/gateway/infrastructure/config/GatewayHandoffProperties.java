package com.voicepulse.gateway.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Fail-fast configuration properties for operator handoff completion behavior on the caller
 * WebSocket.
 *
 * @param completionDrainMs milliseconds to keep the caller WebSocket open after {@code
 *     HANDOFF_COMPLETED} so the Softphone can play its completion chime
 */
@ConfigurationProperties(prefix = "voicepulse.gateway.handoff")
public record GatewayHandoffProperties(long completionDrainMs) {

    @ConstructorBinding
    public GatewayHandoffProperties {
        if (completionDrainMs <= 0) {
            throw new IllegalArgumentException(
                    "voicepulse.gateway.handoff.completion-drain-ms must be positive, got: "
                            + completionDrainMs);
        }
    }
}
