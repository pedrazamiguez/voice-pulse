package com.voicepulse.gateway.infrastructure.kafka;

import com.voicepulse.gateway.infrastructure.config.GatewayKafkaProperties;
import com.voicepulse.gateway.infrastructure.echo.EchoLatencyTracker;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.shared.event.AudioChunkEnvelope;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;

/**
 * Post-Kafka-ACK callback that echoes the on-heap PCM payload back to the caller's WebSocket
 * session when {@code voicepulse.gateway.kafka.echo-on-ack} is enabled.
 *
 * <p>Wraps the on-heap {@code byte[]} payload from {@link AudioChunkEnvelope} and never retains
 * direct Netty {@code ByteBuf} instances across asynchronous Kafka callbacks.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnBean(ConcurrentSessionRegistry.class)
public class WebSocketKafkaAckEchoCallback implements KafkaAckCallback {

    private final @NonNull ConcurrentSessionRegistry sessionRegistry;
    private final @NonNull EchoLatencyTracker echoLatencyTracker;
    private final @NonNull GatewayKafkaProperties properties;

    @Override
    public void onAck(CallId callId, AudioChunkEnvelope envelope) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(envelope, "envelope cannot be null");

        if (!properties.echoOnAck()) {
            return;
        }

        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        Optional<WebSocketSession> sessionOpt = sessionRegistry.getSession(sessionId);
        if (sessionOpt.isEmpty() || !sessionOpt.get().isOpen()) {
            log.debug(
                    "Skipping ACK echo: active WebSocket session not found or closed for callId={}",
                    sessionId);
            return;
        }

        WebSocketSession session = sessionOpt.get();
        long rttMicros =
                Math.max(0L, ChronoUnit.MICROS.between(envelope.timestamp(), Instant.now()));
        echoLatencyTracker.record(sessionId, envelope.sequenceNumber(), rttMicros);

        byte[] payload = envelope.payload();
        WebSocketMessage echoMessage = session.binaryMessage(factory -> factory.wrap(payload));
        boolean emitted = sessionRegistry.emitMessage(sessionId, echoMessage);
        if (!emitted) {
            log.warn(
                    "Backpressure drop: failed to emit ACK echo frame for callId={}, seq={}",
                    sessionId,
                    envelope.sequenceNumber());
        }
    }
}
