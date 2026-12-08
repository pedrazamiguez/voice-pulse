package com.voicepulse.conversation.infrastructure.kafka.producer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voicepulse.conversation.infrastructure.kafka.config.KafkaTopicProperties;
import com.voicepulse.conversation.infrastructure.kafka.config.KafkaTopicSpec;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import com.voicepulse.shared.model.CallId;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

@ExtendWith(MockitoExtension.class)
@DisplayName("KafkaOutboundAudioPublisher Unit Tests")
class KafkaOutboundAudioPublisherTest {

    private static final String OUTBOUND_TOPIC = "telephony.calls.outbound";

    @Mock private KafkaTemplate<String, OutboundAudioChunkEnvelope> kafkaTemplate;

    @Captor private ArgumentCaptor<String> topicCaptor;
    @Captor private ArgumentCaptor<String> keyCaptor;
    @Captor private ArgumentCaptor<OutboundAudioChunkEnvelope> envelopeCaptor;

    private KafkaOutboundAudioPublisher publisher;

    @BeforeEach
    void setUp() {
        KafkaTopicSpec raw =
                new KafkaTopicSpec("telephony.calls.raw", 12, (short) 1, Duration.ofHours(1), null);
        KafkaTopicSpec control =
                new KafkaTopicSpec(
                        "telephony.calls.control", 12, (short) 1, Duration.ofHours(1), null);
        KafkaTopicSpec outbound =
                new KafkaTopicSpec(OUTBOUND_TOPIC, 12, (short) 1, Duration.ofHours(1), null);
        KafkaTopicSpec ticketsIntent =
                new KafkaTopicSpec(
                        "telephony.tickets.intent", 6, (short) 1, Duration.ofHours(168), null);
        KafkaTopicSpec dlq =
                new KafkaTopicSpec(
                        "telephony.calls.dlq", 3, (short) 1, Duration.ofHours(336), null);
        KafkaTopicProperties topicProperties =
                new KafkaTopicProperties(raw, control, outbound, ticketsIntent, dlq);

        publisher = new KafkaOutboundAudioPublisher(kafkaTemplate, topicProperties);
    }

    @Test
    @DisplayName(
            "publish sends OutboundAudioChunkEnvelope to telephony.calls.outbound keyed by"
                    + " callId.toString()")
    void publish_sendsWithCallIdPartitionKey() {
        CallId callId = CallId.generate();
        Instant now = Instant.now();
        OutboundAudioChunkEnvelope envelope =
                new OutboundAudioChunkEnvelope(callId, 1L, 0L, now, new byte[640], true);

        RecordMetadata metadata =
                new RecordMetadata(
                        new TopicPartition(OUTBOUND_TOPIC, 4), 0L, 0, now.toEpochMilli(), 0, 0);
        SendResult<String, OutboundAudioChunkEnvelope> sendResult =
                new SendResult<>(null, metadata);
        when(kafkaTemplate.send(eq(OUTBOUND_TOPIC), eq(callId.toString()), eq(envelope)))
                .thenReturn(CompletableFuture.completedFuture(sendResult));

        publisher.publish(envelope);

        verify(kafkaTemplate)
                .send(topicCaptor.capture(), keyCaptor.capture(), envelopeCaptor.capture());

        assertThat(topicCaptor.getValue()).isEqualTo(OUTBOUND_TOPIC);
        assertThat(keyCaptor.getValue()).isEqualTo(callId.toString());
        assertThat(envelopeCaptor.getValue()).isEqualTo(envelope);
    }

    @Test
    @DisplayName("publish handles asynchronous Kafka error gracefully without throwing")
    void publish_asyncError_logsWithoutThrowing() {
        CallId callId = CallId.generate();
        OutboundAudioChunkEnvelope envelope =
                new OutboundAudioChunkEnvelope(callId, 2L, 3L, Instant.now(), new byte[640], false);

        when(kafkaTemplate.send(eq(OUTBOUND_TOPIC), eq(callId.toString()), eq(envelope)))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("Broker down")));

        publisher.publish(envelope);

        verify(kafkaTemplate).send(OUTBOUND_TOPIC, callId.toString(), envelope);
    }

    @Test
    @DisplayName("publish rejects null envelope")
    void publish_nullEnvelope_throwsNullPointerException() {
        assertThatThrownBy(() -> publisher.publish(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("envelope cannot be null");
    }

    @Test
    @DisplayName("publish awaits final chunk completion and handles timeout fail-open")
    void publish_finalChunk_awaitsCompletionFailOpenOnTimeout() {
        CallId callId = CallId.generate();
        OutboundAudioChunkEnvelope envelope =
                new OutboundAudioChunkEnvelope(callId, 3L, 5L, Instant.now(), new byte[640], true);

        CompletableFuture<SendResult<String, OutboundAudioChunkEnvelope>> pending =
                new CompletableFuture<SendResult<String, OutboundAudioChunkEnvelope>>() {
                    @Override
                    public SendResult<String, OutboundAudioChunkEnvelope> get(
                            long timeout, TimeUnit unit) throws TimeoutException {
                        throw new TimeoutException("broker slow");
                    }
                };
        when(kafkaTemplate.send(eq(OUTBOUND_TOPIC), eq(callId.toString()), eq(envelope)))
                .thenReturn(pending);

        publisher.publish(envelope);

        verify(kafkaTemplate).send(OUTBOUND_TOPIC, callId.toString(), envelope);
    }
}
