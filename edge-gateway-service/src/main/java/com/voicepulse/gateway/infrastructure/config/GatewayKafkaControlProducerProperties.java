package com.voicepulse.gateway.infrastructure.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast configuration properties mapped to {@code voicepulse.gateway.kafka.control-producer}.
 */
@ConfigurationProperties(prefix = "voicepulse.gateway.kafka.control-producer")
public record GatewayKafkaControlProducerProperties(
        String acks, boolean enableIdempotence, Duration sendTimeout) {

    public GatewayKafkaControlProducerProperties {
        if (acks == null || acks.isBlank()) {
            throw new IllegalArgumentException("acks must not be blank");
        }
        if (sendTimeout == null || sendTimeout.isNegative() || sendTimeout.isZero()) {
            throw new IllegalArgumentException("sendTimeout must be positive: " + sendTimeout);
        }
    }
}
