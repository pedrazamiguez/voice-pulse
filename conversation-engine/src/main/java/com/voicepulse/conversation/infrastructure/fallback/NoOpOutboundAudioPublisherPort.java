package com.voicepulse.conversation.infrastructure.fallback;

import com.voicepulse.conversation.domain.ports.outbound.OutboundAudioPublisherPort;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

/**
 * Fallback no-op implementation of {@link OutboundAudioPublisherPort} (Null Object Pattern).
 *
 * <p>Registered as a Spring {@link Fallback} bean so that concrete Kafka outbound audio publishers
 * supersede it automatically when enabled.
 */
@Slf4j
@Fallback
@Component
public class NoOpOutboundAudioPublisherPort implements OutboundAudioPublisherPort {

    @Override
    public void publish(OutboundAudioChunkEnvelope envelope) {
        Objects.requireNonNull(envelope, "envelope cannot be null");
        log.debug(
                "No-op OutboundAudioPublisherPort.publish: callId={}, turnId={}, seq={},"
                        + " isFinal={}",
                envelope.callId(),
                envelope.turnId(),
                envelope.sequenceNumber(),
                envelope.isFinalChunk());
    }
}
