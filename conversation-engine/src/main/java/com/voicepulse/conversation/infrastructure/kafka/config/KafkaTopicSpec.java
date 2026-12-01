package com.voicepulse.conversation.infrastructure.kafka.config;

import java.time.Duration;

/**
 * Top-level topic topology specification for Conversation Engine Kafka topic provisioning.
 *
 * @param name Kafka topic name
 * @param partitions number of partitions
 * @param replicationFactor replication factor
 * @param retention message retention duration
 * @param segmentBytes optional log segment size in bytes
 */
public record KafkaTopicSpec(
        String name,
        int partitions,
        short replicationFactor,
        Duration retention,
        Long segmentBytes) {

    public KafkaTopicSpec {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (partitions <= 0) {
            throw new IllegalArgumentException("partitions must be positive: " + partitions);
        }
        if (replicationFactor <= 0) {
            throw new IllegalArgumentException(
                    "replicationFactor must be positive: " + replicationFactor);
        }
        if (retention == null || retention.isNegative() || retention.isZero()) {
            throw new IllegalArgumentException("retention must be positive: " + retention);
        }
    }
}
