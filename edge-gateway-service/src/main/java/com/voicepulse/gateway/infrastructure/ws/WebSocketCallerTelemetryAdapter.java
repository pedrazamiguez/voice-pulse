package com.voicepulse.gateway.infrastructure.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voicepulse.gateway.domain.ports.outbound.CallerTelemetryDeliveryPort;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.shared.event.CallTelemetrySignal;
import com.voicepulse.shared.event.CallTelemetryType;
import com.voicepulse.shared.model.CallSessionId;
import java.util.Objects;
import java.util.Optional;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;

/**
 * Secondary WebSocket adapter implementing {@link CallerTelemetryDeliveryPort} by serializing
 * {@link CallTelemetrySignal} events into JSON text frames emitted to {@link
 * ConcurrentSessionRegistry}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebSocketCallerTelemetryAdapter implements CallerTelemetryDeliveryPort {

    private final @NonNull ConcurrentSessionRegistry sessionRegistry;
    private final @NonNull ObjectMapper objectMapper;

    @Override
    public boolean deliverTelemetry(CallSessionId sessionId, CallTelemetrySignal signal) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        Objects.requireNonNull(signal, "signal cannot be null");

        Optional<WebSocketSession> sessionOpt = sessionRegistry.getSession(sessionId);
        if (sessionOpt.isEmpty() || !sessionOpt.get().isOpen()) {
            log.debug(
                    "Suppressed caller telemetry: WebSocket absent or closed, callId={}, type={}",
                    sessionId,
                    signal.telemetryType());
            return false;
        }

        String jsonPayload;
        try {
            jsonPayload = objectMapper.writeValueAsString(CallerTelemetryWsDto.fromSignal(signal));
        } catch (JsonProcessingException ex) {
            log.warn(
                    "Failed to serialize caller telemetry signal: callId={}, type={}",
                    sessionId,
                    signal.telemetryType(),
                    ex);
            return false;
        }

        WebSocketSession callerSession = sessionOpt.get();
        WebSocketMessage textMessage = callerSession.textMessage(jsonPayload);
        try {
            boolean emitted =
                    signal.telemetryType() == CallTelemetryType.HANDOFF_COMPLETED
                            ? sessionRegistry.emitFinalMessageAndComplete(sessionId, textMessage)
                            : sessionRegistry.emitMessage(sessionId, textMessage);
            if (!emitted) {
                NettyBufferReleaser.release(textMessage);
            }
            return emitted;
        } catch (RuntimeException ex) {
            NettyBufferReleaser.release(textMessage);
            log.warn(
                    "Failed to emit caller telemetry WebSocket frame: callId={}, type={}",
                    sessionId,
                    signal.telemetryType(),
                    ex);
            return false;
        }
    }
}
