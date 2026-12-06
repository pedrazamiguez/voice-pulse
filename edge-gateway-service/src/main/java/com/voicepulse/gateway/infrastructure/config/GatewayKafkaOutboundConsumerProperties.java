package com.voicepulse.gateway.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast configuration properties bound to {@code voicepulse.gateway.kafka.outbound-consumer}
 * for the outbound bot TTS audio Kafka consumer.
 */
@ConfigurationProperties(prefix = "voicepulse.gateway.kafka.outbound-consumer")
public record GatewayKafkaOutboundConsumerProperties(String consumerGroup, int concurrency) {

    public GatewayKafkaOutboundConsumerProperties {
        if (consumerGroup == null || consumerGroup.isBlank()) {
            throw new IllegalArgumentException("consumerGroup must not be blank");
        }
        if (concurrency <= 0) {
            throw new IllegalArgumentException("concurrency must be positive: " + concurrency);
        }
    }
}
