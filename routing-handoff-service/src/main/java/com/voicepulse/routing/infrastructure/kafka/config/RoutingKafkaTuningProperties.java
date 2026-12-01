package com.voicepulse.routing.infrastructure.kafka.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast Kafka producer/consumer throughput tuning properties mapped to {@code
 * voicepulse.routing.kafka.tuning}.
 */
@ConfigurationProperties(prefix = "voicepulse.routing.kafka.tuning")
public record RoutingKafkaTuningProperties(
        int producerBatchSize,
        Duration producerLinger,
        long producerBufferMemory,
        String producerCompressionType,
        int consumerMaxPollRecords,
        int consumerFetchMinBytes,
        Duration consumerFetchMaxWait) {

    public RoutingKafkaTuningProperties {
        if (producerBatchSize <= 0) {
            throw new IllegalArgumentException(
                    "producerBatchSize must be positive: " + producerBatchSize);
        }
        if (producerLinger == null || producerLinger.isNegative()) {
            throw new IllegalArgumentException(
                    "producerLinger must be non-negative: " + producerLinger);
        }
        if (producerBufferMemory <= 0) {
            throw new IllegalArgumentException(
                    "producerBufferMemory must be positive: " + producerBufferMemory);
        }
        if (producerCompressionType == null || producerCompressionType.isBlank()) {
            throw new IllegalArgumentException("producerCompressionType must not be blank");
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
