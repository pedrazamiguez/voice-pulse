package com.voicepulse.conversation.infrastructure.kafka.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast Kafka producer batching, compression, and durability configuration properties mapped to
 * {@code voicepulse.conversation.kafka.producer}.
 */
@ConfigurationProperties(prefix = "voicepulse.conversation.kafka.producer")
public record ConversationKafkaProducerProperties(
        int batchSize,
        Duration linger,
        long bufferMemory,
        String compressionType,
        String acks,
        boolean enableIdempotence) {

    public ConversationKafkaProducerProperties {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive: " + batchSize);
        }
        if (linger == null || linger.isNegative()) {
            throw new IllegalArgumentException("linger must be non-negative: " + linger);
        }
        if (bufferMemory <= 0) {
            throw new IllegalArgumentException("bufferMemory must be positive: " + bufferMemory);
        }
        if (compressionType == null || compressionType.isBlank()) {
            throw new IllegalArgumentException("compressionType must not be blank");
        }
        if (acks == null || acks.isBlank()) {
            throw new IllegalArgumentException("acks must not be blank");
        }
    }
}
