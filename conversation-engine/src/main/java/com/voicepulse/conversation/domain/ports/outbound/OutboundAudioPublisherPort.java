package com.voicepulse.conversation.domain.ports.outbound;

import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;

/**
 * Driven (outbound) port for publishing synthesized bot audio chunks to the gateway delivery stream
 * ({@code telephony.calls.outbound}).
 */
public interface OutboundAudioPublisherPort {

    /**
     * Publishes an outbound audio chunk envelope keyed by {@code envelope.callId().toString()}.
     *
     * @param envelope outbound audio chunk envelope
     */
    void publish(OutboundAudioChunkEnvelope envelope);
}
