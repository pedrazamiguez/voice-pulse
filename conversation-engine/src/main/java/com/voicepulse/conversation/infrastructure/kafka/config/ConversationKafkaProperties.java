package com.voicepulse.conversation.infrastructure.kafka.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Fail-fast configuration properties mapped to {@code voicepulse.conversation.kafka}. */
@ConfigurationProperties(prefix = "voicepulse.conversation.kafka")
public record ConversationKafkaProperties(
        boolean enabled,
        String consumerGroup,
        int concurrency,
        String autoOffsetReset,
        int workerPoolSize,
        int consumerMaxPollRecords,
        int consumerFetchMinBytes,
        Duration consumerFetchMaxWait) {

    public ConversationKafkaProperties {
        if (consumerGroup == null || consumerGroup.isBlank()) {
            throw new IllegalArgumentException("consumerGroup must not be blank");
        }
        if (concurrency <= 0) {
            throw new IllegalArgumentException("concurrency must be positive: " + concurrency);
        }
        if (autoOffsetReset == null || autoOffsetReset.isBlank()) {
            throw new IllegalArgumentException("autoOffsetReset must not be blank");
        }
        if (workerPoolSize <= 0) {
            throw new IllegalArgumentException(
                    "workerPoolSize must be positive, but was: " + workerPoolSize);
        }
        if (consumerMaxPollRecords <= 0) {
            throw new IllegalArgumentException(
                    "consumerMaxPollRecords must be positive: " + consumerMaxPollRecords);
        }
        if (consumerFetchMinBytes <= 0) {
            throw new IllegalArgumentException(
                    "consumerFetchMinBytes must be positive: " + consumerFetchMinBytes);
        }
        if (consumerFetchMaxWait == null
                || consumerFetchMaxWait.isNegative()
                || consumerFetchMaxWait.isZero()) {
            throw new IllegalArgumentException(
                    "consumerFetchMaxWait must be positive: " + consumerFetchMaxWait);
        }
    }
}
