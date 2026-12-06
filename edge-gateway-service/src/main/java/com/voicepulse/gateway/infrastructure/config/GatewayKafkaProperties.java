package com.voicepulse.gateway.infrastructure.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Fail-fast configuration properties mapped to {@code voicepulse.gateway.kafka}. */
@ConfigurationProperties(prefix = "voicepulse.gateway.kafka")
public record GatewayKafkaProperties(
        String topic,
        String controlTopic,
        String outboundTopic,
        String consumerGroup,
        Duration sendTimeout,
        long bufferMemory,
        Duration maxBlockTimeout,
        int batchSize,
        Duration linger,
        String compressionType,
        String acks,
        int controlConsumerConcurrency,
        boolean echoOnAck) {

    public GatewayKafkaProperties {
        if (topic == null || topic.isBlank()) {
            throw new IllegalArgumentException("topic must not be blank");
        }
        if (controlTopic == null || controlTopic.isBlank()) {
            throw new IllegalArgumentException("controlTopic must not be blank");
        }
        if (outboundTopic == null || outboundTopic.isBlank()) {
            throw new IllegalArgumentException("outboundTopic must not be blank");
        }
        if (consumerGroup == null || consumerGroup.isBlank()) {
            throw new IllegalArgumentException("consumerGroup must not be blank");
        }
        if (sendTimeout == null || sendTimeout.isNegative() || sendTimeout.isZero()) {
            throw new IllegalArgumentException("sendTimeout must be positive: " + sendTimeout);
        }
        if (bufferMemory <= 0) {
            throw new IllegalArgumentException("bufferMemory must be positive: " + bufferMemory);
        }
        if (maxBlockTimeout == null || maxBlockTimeout.isNegative() || maxBlockTimeout.isZero()) {
            throw new IllegalArgumentException(
                    "maxBlockTimeout must be positive: " + maxBlockTimeout);
        }
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive: " + batchSize);
        }
        if (linger == null || linger.isNegative()) {
            throw new IllegalArgumentException("linger must be non-negative: " + linger);
        }
        if (compressionType == null || compressionType.isBlank()) {
            throw new IllegalArgumentException("compressionType must not be blank");
        }
        if (acks == null || acks.isBlank()) {
            throw new IllegalArgumentException("acks must not be blank");
        }
        if (controlConsumerConcurrency <= 0) {
            throw new IllegalArgumentException(
                    "controlConsumerConcurrency must be positive: " + controlConsumerConcurrency);
        }
    }
}
