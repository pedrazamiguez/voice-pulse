package com.voicepulse.conversation.infrastructure.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.conversation.domain.ports.outbound.OutboundAudioPublisherPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpOutboundAudioPublisherPort;
import com.voicepulse.conversation.infrastructure.kafka.producer.KafkaOutboundAudioPublisher;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import com.voicepulse.shared.infrastructure.kafka.serializer.OutboundAudioChunkEnvelopeDeserializer;
import com.voicepulse.shared.model.CallId;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(
        properties = {
            "voicepulse.conversation.kafka.enabled=true",
            "voicepulse.conversation.kafka.concurrency=2",
            "voicepulse.conversation.kafka.control-consumer.concurrency=1",
            "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
            "voicepulse.kafka.topics.raw.name=telephony.calls.raw",
            "voicepulse.kafka.topics.raw.partitions=12",
            "voicepulse.kafka.topics.control.name=telephony.calls.control",
            "voicepulse.kafka.topics.control.partitions=12",
            "voicepulse.kafka.topics.outbound.name=telephony.calls.outbound",
            "voicepulse.kafka.topics.outbound.partitions=12",
            "voicepulse.kafka.topics.dlq.name=telephony.calls.dlq",
            "voicepulse.kafka.topics.dlq.partitions=3"
        })
@EmbeddedKafka(controlledShutdown = true, topics = "telephony.calls.outbound", partitions = 12)
@DirtiesContext
@DisplayName("KafkaOutboundAudioPublisher Kafka Integration Tests")
class KafkaOutboundAudioPublisherIntegrationTest {

    private static final String OUTBOUND_TOPIC = "telephony.calls.outbound";

    @Autowired private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired private OutboundAudioPublisherPort outboundAudioPublisher;

    private Consumer<String, OutboundAudioChunkEnvelope> outboundConsumer;

    @BeforeEach
    void setUp() {
        Map<String, Object> consumerProps =
                KafkaTestUtils.consumerProps("test-outbound-group", "true", embeddedKafkaBroker);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        consumerProps.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG,
                OutboundAudioChunkEnvelopeDeserializer.class);

        DefaultKafkaConsumerFactory<String, OutboundAudioChunkEnvelope> consumerFactory =
                new DefaultKafkaConsumerFactory<>(consumerProps);
        outboundConsumer = consumerFactory.createConsumer();
        outboundConsumer.subscribe(Collections.singletonList(OUTBOUND_TOPIC));
    }

    @AfterEach
    void tearDown() {
        if (outboundConsumer != null) {
            outboundConsumer.close();
        }
    }

    @Test
    @DisplayName(
            "KafkaOutboundAudioPublisher supersedes fallback bean and publishes binary"
                    + " OutboundAudioChunkEnvelope partitioned by callId")
    void publishesOutboundAudioChunkWithCallIdPartitionKey() {
        assertThat(outboundAudioPublisher)
                .isInstanceOf(KafkaOutboundAudioPublisher.class)
                .isNotInstanceOf(NoOpOutboundAudioPublisherPort.class);

        CallId callId = CallId.generate();
        Instant now = Instant.parse("2026-12-06T12:10:00Z");
        byte[] pcm = new byte[640];
        pcm[0] = 0x22;
        pcm[639] = 0x44;
        OutboundAudioChunkEnvelope envelope =
                new OutboundAudioChunkEnvelope(callId, 3L, 7L, now, pcm, true);

        outboundAudioPublisher.publish(envelope);

        ConsumerRecords<String, OutboundAudioChunkEnvelope> records =
                KafkaTestUtils.getRecords(outboundConsumer, Duration.ofSeconds(5));

        assertThat(records).isNotEmpty();

        ConsumerRecord<String, OutboundAudioChunkEnvelope> received = null;
        for (ConsumerRecord<String, OutboundAudioChunkEnvelope> record : records) {
            if (callId.toString().equals(record.key())) {
                received = record;
                break;
            }
        }

        assertThat(received).isNotNull();
        assertThat(received.key()).isEqualTo(callId.toString());
        assertThat(received.value()).isEqualTo(envelope);
    }
}
