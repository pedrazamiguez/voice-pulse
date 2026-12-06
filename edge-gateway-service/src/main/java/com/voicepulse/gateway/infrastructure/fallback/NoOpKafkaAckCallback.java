package com.voicepulse.gateway.infrastructure.fallback;

import com.voicepulse.gateway.infrastructure.kafka.KafkaAckCallback;
import com.voicepulse.shared.event.AudioChunkEnvelope;
import com.voicepulse.shared.model.CallId;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

/**
 * Null Object fallback implementation of {@link KafkaAckCallback} used when no active WebSocket
 * echo callback is registered.
 */
@Fallback
@Component
public class NoOpKafkaAckCallback implements KafkaAckCallback {

    @Override
    public void onAck(CallId callId, AudioChunkEnvelope envelope) {
        // Intentional no-op fallback
    }
}
