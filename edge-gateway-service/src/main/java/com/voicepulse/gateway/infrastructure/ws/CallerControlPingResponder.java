package com.voicepulse.gateway.infrastructure.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.shared.model.CallSessionId;
import java.util.Objects;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;

/**
 * Cohesive WebSocket control responder that parses inbound Softphone {@code PING} JSON commands and
 * emits {@code PONG} frames via {@link ConcurrentSessionRegistry} with deterministic Netty buffer
 * release.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CallerControlPingResponder {

    private static final String PING_TYPE = "PING";

    private final @NonNull ConcurrentSessionRegistry sessionRegistry;
    private final @NonNull ObjectMapper objectMapper;

    /**
     * Parses a raw WebSocket text payload and, if it represents a {@code PING} command, emits a
     * corresponding {@code PONG} JSON frame to the caller session.
     *
     * <p>Non-{@code PING}, blank, or malformed payloads are ignored fail-open without throwing.
     *
     * @param sessionId active call session identifier
     * @param session active WebSocket session
     * @param rawText inbound UTF-8 text payload
     * @return {@code true} if a {@code PONG} frame was successfully queued, {@code false} otherwise
     */
    public boolean tryHandlePing(
            CallSessionId sessionId, WebSocketSession session, String rawText) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        Objects.requireNonNull(session, "session cannot be null");

        if (rawText == null || rawText.isBlank()) {
            return false;
        }

        CallerPingCommand command;
        try {
            command = objectMapper.readValue(rawText, CallerPingCommand.class);
        } catch (JsonProcessingException ex) {
            log.debug("Ignoring non-JSON or malformed caller text frame: callId={}", sessionId, ex);
            return false;
        }

        if (command == null
                || command.type() == null
                || !PING_TYPE.equalsIgnoreCase(command.type().trim())) {
            return false;
        }

        if (!session.isOpen()) {
            log.debug("Suppressed PONG response: WebSocket closed for callId={}", sessionId);
            return false;
        }

        String pongPayload;
        try {
            pongPayload =
                    objectMapper.writeValueAsString(CallerPongWsDto.pong(sessionId, command.ts()));
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize PONG response: callId={}", sessionId, ex);
            return false;
        }

        WebSocketMessage pongMessage = session.textMessage(pongPayload);
        try {
            boolean emitted = sessionRegistry.emitMessage(sessionId, pongMessage);
            if (!emitted) {
                NettyBufferReleaser.release(pongMessage);
            }
            return emitted;
        } catch (RuntimeException ex) {
            NettyBufferReleaser.release(pongMessage);
            log.warn("Failed to emit PONG WebSocket frame: callId={}", sessionId, ex);
            return false;
        }
    }
}
