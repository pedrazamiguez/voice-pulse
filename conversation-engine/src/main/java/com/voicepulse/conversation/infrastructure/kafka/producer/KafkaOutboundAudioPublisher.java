package com.voicepulse.conversation.infrastructure.kafka.producer;

import com.voicepulse.conversation.domain.ports.outbound.OutboundAudioPublisherPort;
import com.voicepulse.conversation.infrastructure.kafka.config.KafkaTopicProperties;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

/**
 * Secondary outbound infrastructure adapter implementing {@link OutboundAudioPublisherPort}.
 *
 * <p>Publishes binary {@link OutboundAudioChunkEnvelope} PCM audio chunks to {@code
 * telephony.calls.outbound}, strictly enforcing the Partition Key Mandate ({@code
 * envelope.callId().toString()}) for deterministic in-order playback per call.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaOutboundAudioPublisher implements OutboundAudioPublisherPort {

    private static final String DEFAULT_OUTBOUND_TOPIC = "telephony.calls.outbound";

    private final @NonNull KafkaTemplate<String, OutboundAudioChunkEnvelope> kafkaTemplate;
    private final @NonNull KafkaTopicProperties topicProperties;

    @Override
    public void publish(OutboundAudioChunkEnvelope envelope) {
        Objects.requireNonNull(envelope, "envelope cannot be null");
        Objects.requireNonNull(envelope.callId(), "envelope callId cannot be null");

        String topic =
                (topicProperties.outbound() != null
                                && topicProperties.outbound().name() != null
                                && !topicProperties.outbound().name().isBlank())
                        ? topicProperties.outbound().name()
                        : DEFAULT_OUTBOUND_TOPIC;
        String messageKey = envelope.callId().toString();

        CompletableFuture<SendResult<String, OutboundAudioChunkEnvelope>> future =
                kafkaTemplate.send(topic, messageKey, envelope);

        future.whenComplete(
                (result, ex) -> {
                    if (ex != null) {
                        log.error(
                                "Failed to publish OutboundAudioChunkEnvelope: topic={},"
                                        + " callId={}, turnId={}, seq={}",
                                topic,
                                messageKey,
                                envelope.turnId(),
                                envelope.sequenceNumber(),
                                ex);
                    } else {
                        log.debug(
                                "OutboundAudioChunkEnvelope published: topic={}, callId={},"
                                        + " turnId={}, seq={}, isFinal={}, partition={}, offset={}",
                                topic,
                                messageKey,
                                envelope.turnId(),
                                envelope.sequenceNumber(),
                                envelope.isFinalChunk(),
                                result.getRecordMetadata().partition(),
                                result.getRecordMetadata().offset());
                    }
                });
    }
}
