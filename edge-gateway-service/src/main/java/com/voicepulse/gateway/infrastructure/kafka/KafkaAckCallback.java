package com.voicepulse.gateway.infrastructure.kafka;

import com.voicepulse.shared.event.AudioChunkEnvelope;
import com.voicepulse.shared.model.CallId;

/**
 * Callback SPI invoked after the Kafka broker acknowledges an {@link AudioChunkEnvelope} publish.
 */
public interface KafkaAckCallback {

    /**
     * Handles post-ACK processing for a published audio chunk envelope.
     *
     * @param callId call identifier
     * @param envelope published audio chunk envelope
     */
    void onAck(CallId callId, AudioChunkEnvelope envelope);
}
