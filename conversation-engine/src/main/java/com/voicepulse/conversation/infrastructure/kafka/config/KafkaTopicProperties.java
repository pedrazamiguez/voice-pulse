package com.voicepulse.conversation.infrastructure.kafka.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration properties defining Kafka broker topic topologies for Conversation Engine. */
@ConfigurationProperties(prefix = "voicepulse.kafka.topics")
public record KafkaTopicProperties(
        KafkaTopicSpec raw,
        KafkaTopicSpec control,
        KafkaTopicSpec outbound,
        KafkaTopicSpec ticketsIntent,
        KafkaTopicSpec dlq) {}
