package com.voicepulse.gateway.infrastructure.kafka;

import com.voicepulse.gateway.domain.ports.outbound.CallControlPublisherPort;
import com.voicepulse.gateway.infrastructure.config.GatewayKafkaControlProducerProperties;
import com.voicepulse.gateway.infrastructure.config.GatewayKafkaProperties;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.event.CallStarted;
import com.voicepulse.shared.event.CallTerminated;
import com.voicepulse.shared.infrastructure.tracing.KafkaHeadersTracePropagator;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

/**
 * Non-blocking Kafka outbound adapter implementing {@link CallControlPublisherPort}.
 *
 * <p>Emits {@link CallStarted} and {@link CallTerminated} signaling envelopes to {@code
 * telephony.calls.control} strictly keyed by {@code callId.toString()} without blocking Netty
 * event-loop threads.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "voicepulse.gateway",
        name = "audio-publisher",
        havingValue = "kafka",
        matchIfMissing = true)
public class KafkaCallControlPublisher implements CallControlPublisherPort {

    private final @NonNull KafkaTemplate<String, CallControlEnvelope> callControlKafkaTemplate;
    private final @NonNull GatewayKafkaProperties kafkaProperties;
    private final @NonNull GatewayKafkaControlProducerProperties controlProducerProperties;
    private final @NonNull KafkaHeadersTracePropagator tracePropagator;

    @Override
    public void publishCallStarted(CallStarted event) {
        Objects.requireNonNull(event, "event cannot be null");
        publishControlEvent(event);
    }

    @Override
    public void publishCallTerminated(CallTerminated event) {
        Objects.requireNonNull(event, "event cannot be null");
        publishControlEvent(event);
    }

    private void publishControlEvent(CallControlEnvelope envelope) {
        String topic = kafkaProperties.controlTopic();
        String partitionKey = envelope.callId().toString();
        ProducerRecord<String, CallControlEnvelope> record =
                new ProducerRecord<>(topic, partitionKey, envelope);
        tracePropagator.injectCurrentContext(record.headers());

        try {
            CompletableFuture<SendResult<String, CallControlEnvelope>> future =
                    callControlKafkaTemplate.send(record);
            future.orTimeout(
                            controlProducerProperties.sendTimeout().toMillis(),
                            TimeUnit.MILLISECONDS)
                    .whenComplete(
                            (result, ex) -> {
                                if (ex != null) {
                                    log.error(
                                            "Failed to publish call control event: callId={},"
                                                    + " seq={}, event={}, topic={}, error={}",
                                            partitionKey,
                                            envelope.sequenceNumber(),
                                            envelope.getClass().getSimpleName(),
                                            topic,
                                            ex.getMessage(),
                                            ex);
                                } else if (result != null && result.getRecordMetadata() != null) {
                                    log.debug(
                                            "Published call control event: callId={}, seq={},"
                                                    + " event={}, topic={}, partition={},"
                                                    + " offset={}",
                                            partitionKey,
                                            envelope.sequenceNumber(),
                                            envelope.getClass().getSimpleName(),
                                            topic,
                                            result.getRecordMetadata().partition(),
                                            result.getRecordMetadata().offset());
                                }
                            });
        } catch (Exception ex) {
            log.error(
                    "Synchronous failure publishing call control event: callId={}, seq={},"
                            + " event={}, topic={}, error={}",
                    partitionKey,
                    envelope.sequenceNumber(),
                    envelope.getClass().getSimpleName(),
                    topic,
                    ex.getMessage(),
                    ex);
        }
    }
}
