package com.voicepulse.gateway.infrastructure.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voicepulse.gateway.infrastructure.config.GatewayKafkaControlProducerProperties;
import com.voicepulse.gateway.infrastructure.config.GatewayKafkaProperties;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.event.CallStarted;
import com.voicepulse.shared.event.CallTerminated;
import com.voicepulse.shared.infrastructure.tracing.KafkaHeadersTracePropagator;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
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
@DisplayName("KafkaCallControlPublisher Unit Tests")
class KafkaCallControlPublisherTest {

    private static final String CONTROL_TOPIC = "telephony.calls.control";

    @Mock private KafkaTemplate<String, CallControlEnvelope> kafkaTemplate;

    @Captor private ArgumentCaptor<ProducerRecord<String, CallControlEnvelope>> recordCaptor;

    private KafkaCallControlPublisher publisher;

    @BeforeEach
    void setUp() {
        GatewayKafkaProperties kafkaProperties =
                new GatewayKafkaProperties(
                        "telephony.calls.raw",
                        CONTROL_TOPIC,
                        "telephony.calls.outbound",
                        "edge-gateway-control-workers",
                        Duration.ofSeconds(3),
                        67108864L,
                        Duration.ofSeconds(3),
                        65536,
                        Duration.ofMillis(5),
                        "lz4",
                        "1",
                        4,
                        false);
        GatewayKafkaControlProducerProperties producerProperties =
                new GatewayKafkaControlProducerProperties("all", true, Duration.ofSeconds(3));
        publisher =
                new KafkaCallControlPublisher(
                        kafkaTemplate,
                        kafkaProperties,
                        producerProperties,
                        KafkaHeadersTracePropagator.noOp());
    }

    @Test
    @DisplayName("publishCallStarted emits CallStarted to control topic keyed by callId.toString()")
    @SuppressWarnings("unchecked")
    void publishCallStarted_enforcesPartitionKeyMandate() {
        CallId callId = CallId.generate();
        Instant now = Instant.now();
        CallStarted event = new CallStarted(callId, 0L, now, AudioFormat.PCM_16KHZ_MONO);

        CompletableFuture<SendResult<String, CallControlEnvelope>> future =
                CompletableFuture.completedFuture(
                        new SendResult<>(
                                null,
                                new RecordMetadata(
                                        new TopicPartition(CONTROL_TOPIC, 0),
                                        0L,
                                        0,
                                        now.toEpochMilli(),
                                        0,
                                        0)));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(future);

        publisher.publishCallStarted(event);

        verify(kafkaTemplate).send(recordCaptor.capture());
        ProducerRecord<String, CallControlEnvelope> record = recordCaptor.getValue();
        assertThat(record.topic()).isEqualTo(CONTROL_TOPIC);
        assertThat(record.key()).isEqualTo(callId.toString());
        assertThat(record.value()).isEqualTo(event);
    }

    @Test
    @DisplayName(
            "publishCallTerminated emits CallTerminated to control topic keyed by"
                    + " callId.toString()")
    @SuppressWarnings("unchecked")
    void publishCallTerminated_enforcesPartitionKeyMandate() {
        CallId callId = CallId.generate();
        Instant now = Instant.now();
        CallTerminated event = new CallTerminated(callId, 12L, now, "CLIENT_HANGUP");

        CompletableFuture<SendResult<String, CallControlEnvelope>> future =
                new CompletableFuture<>();
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(future);

        publisher.publishCallTerminated(event);

        verify(kafkaTemplate).send(recordCaptor.capture());
        ProducerRecord<String, CallControlEnvelope> record = recordCaptor.getValue();
        assertThat(record.topic()).isEqualTo(CONTROL_TOPIC);
        assertThat(record.key()).isEqualTo(callId.toString());
        assertThat(record.value()).isEqualTo(event);
    }

    @Test
    @DisplayName("Handles async and synchronous Kafka send failures without blocking or throwing")
    @SuppressWarnings("unchecked")
    void handlesBrokerFailuresGracefully() {
        CallId callId = CallId.generate();
        CallStarted started =
                new CallStarted(callId, 0L, Instant.now(), AudioFormat.PCM_16KHZ_MONO);
        CallTerminated terminated = new CallTerminated(callId, 1L, Instant.now(), "CLIENT_HANGUP");

        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("Broker down")))
                .thenThrow(new IllegalStateException("Producer closed"));

        assertThatCode(() -> publisher.publishCallStarted(started)).doesNotThrowAnyException();
        assertThatCode(() -> publisher.publishCallTerminated(terminated))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Rejects null lifecycle events")
    void rejectsNullEvents() {
        assertThatThrownBy(() -> publisher.publishCallStarted(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("event cannot be null");

        assertThatThrownBy(() -> publisher.publishCallTerminated(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("event cannot be null");
    }
}
