package com.voicepulse.conversation.infrastructure.kafka.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast configuration properties mapped to {@code
 * voicepulse.conversation.kafka.control-consumer}.
 */
@ConfigurationProperties(prefix = "voicepulse.conversation.kafka.control-consumer")
public record ConversationKafkaControlConsumerProperties(
        String consumerGroup, int concurrency, String autoOffsetReset) {

    public ConversationKafkaControlConsumerProperties {
        if (consumerGroup == null || consumerGroup.isBlank()) {
            throw new IllegalArgumentException("consumerGroup must not be blank");
        }
        if (concurrency <= 0) {
            throw new IllegalArgumentException("concurrency must be positive: " + concurrency);
        }
        if (autoOffsetReset == null || autoOffsetReset.isBlank()) {
            throw new IllegalArgumentException("autoOffsetReset must not be blank");
        }
    }
}
