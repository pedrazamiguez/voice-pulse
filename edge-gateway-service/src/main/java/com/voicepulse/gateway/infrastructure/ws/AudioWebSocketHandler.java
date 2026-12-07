package com.voicepulse.gateway.infrastructure.ws;

import com.voicepulse.gateway.domain.model.DisconnectReason;
import com.voicepulse.gateway.domain.ports.inbound.IngestAudioChunkUseCase;
import com.voicepulse.gateway.domain.ports.inbound.ManageCallSessionUseCase;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.gateway.infrastructure.tracing.WebSocketTraceBridge;
import com.voicepulse.gateway.infrastructure.tracing.WebSocketTraceSession;
import com.voicepulse.shared.model.AudioChunk;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallSessionId;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

/**
 * Primary inbound reactive WebSocket adapter for continuous telephony audio streaming.
 *
 * <p>Listens at {@code /ws/calls/{callId}/audio}, enforces DoS frame boundaries (&lt;= 64 KB),
 * releases Netty ByteBuf memory deterministically, and dispatches frames to domain use cases.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AudioWebSocketHandler implements WebSocketHandler {

    private final @NonNull IngestAudioChunkUseCase ingestAudioChunkUseCase;
    private final @NonNull ManageCallSessionUseCase manageCallSessionUseCase;
    private final @NonNull ConcurrentSessionRegistry sessionRegistry;
    private final @NonNull WebSocketCallUriParser uriParser;
    private final @NonNull WebSocketTraceBridge traceBridge;
    private final @NonNull CallerControlPingResponder pingResponder;

    @Override
    public Mono<Void> handle(WebSocketSession session) {
        WebSocketCallUriParser.ParseResult parseResult = uriParser.parse(session);
        return switch (parseResult) {
            case WebSocketCallUriParser.ParseResult.InvalidPath invalidPath -> {
                log.warn("WebSocket handshake rejected: invalid path {}", invalidPath.path());
                yield session.close(
                        new CloseStatus(1002, "Invalid path: expected /ws/calls/{callId}/audio"));
            }
            case WebSocketCallUriParser.ParseResult.InvalidCallId invalidCallId -> {
                log.warn(
                        "WebSocket handshake rejected: malformed UUID callId {}",
                        invalidCallId.rawCallId());
                yield session.close(
                        new CloseStatus(1007, "Invalid callId format: must be valid UUID"));
            }
            case WebSocketCallUriParser.ParseResult.Success success ->
                    handleSession(session, success.sessionId());
        };
    }

    private Mono<Void> handleSession(WebSocketSession session, CallSessionId sessionId) {
        Flux<WebSocketMessage> outboundFlux = sessionRegistry.registerSession(sessionId, session);
        try {
            if (manageCallSessionUseCase.getSession(sessionId).isEmpty()) {
                manageCallSessionUseCase.startSession(sessionId);
            }
        } catch (Exception ex) {
            log.error("Failed to initialize session for callId: {}", sessionId, ex);
            sessionRegistry.unregisterSession(sessionId);
            return session.close(CloseStatus.SERVER_ERROR);
        }

        AtomicLong sequenceCounter = new AtomicLong(0L);
        WebSocketTraceSession traceSession = traceBridge.startSession(session, sessionId);

        Mono<Void> inbound =
                session.receive()
                        .concatMap(
                                message ->
                                        processMessage(
                                                session,
                                                sessionId,
                                                traceSession,
                                                sequenceCounter,
                                                message))
                        .doOnError(
                                err ->
                                        log.error(
                                                "Inbound pipeline error for callId {}",
                                                sessionId,
                                                err))
                        .then()
                        .doFinally(
                                signalType -> {
                                    handleSessionTermination(sessionId, signalType);
                                    sessionRegistry.remove(sessionId);
                                });

        Mono<Void> outbound =
                session.send(outboundFlux)
                        .then(Mono.defer(() -> closeIfGracefullyCompleted(session, sessionId)))
                        .doOnError(
                                err ->
                                        log.error(
                                                "Outbound pipeline error for callId {}",
                                                sessionId,
                                                err));

        return Mono.when(inbound, outbound)
                .doOnError(
                        err -> log.error("WebSocket handler error for callId {}", sessionId, err))
                .doFinally(
                        signalType -> {
                            traceBridge.closeSession(traceSession);
                            sessionRegistry.remove(sessionId);
                        });
    }

    private Mono<Void> processMessage(
            WebSocketSession session,
            CallSessionId sessionId,
            WebSocketTraceSession traceSession,
            AtomicLong sequenceCounter,
            WebSocketMessage message) {
        if (message.getType() == WebSocketMessage.Type.TEXT) {
            return processTextMessage(session, sessionId, message);
        }

        if (message.getType() != WebSocketMessage.Type.BINARY) {
            NettyBufferReleaser.release(message);
            return Mono.empty();
        }

        if (sessionRegistry.isBackpressurePaused(sessionId)) {
            log.debug("Dropping inbound audio frame under backpressure: callId={}", sessionId);
            NettyBufferReleaser.release(message);
            return Mono.empty();
        }

        DataBuffer dataBuffer = message.getPayload();
        DataBufferUtils.retain(dataBuffer);
        int readableBytes = dataBuffer.readableByteCount();

        if (readableBytes > AudioChunk.MAX_CHUNK_SIZE_BYTES) {
            log.warn(
                    "DoS Guard: Frame size exceeds limit: {} bytes > {} bytes",
                    readableBytes,
                    AudioChunk.MAX_CHUNK_SIZE_BYTES);
            NettyBufferReleaser.release(dataBuffer);
            manageCallSessionUseCase.terminateSession(sessionId, DisconnectReason.PROTOCOL_ERROR);
            return session.close(new CloseStatus(1009, "Payload exceeds 64 KB limit"));
        }

        try {
            byte[] pcmData = new byte[readableBytes];
            dataBuffer.read(pcmData);
            long seq = sequenceCounter.getAndIncrement();
            AudioChunk chunk =
                    new AudioChunk(
                            sessionId, seq, Instant.now(), pcmData, AudioFormat.PCM_16KHZ_MONO);
            traceBridge.runInFrameScope(
                    traceSession, seq, () -> ingestAudioChunkUseCase.ingestAudioChunk(chunk));
            return Mono.empty();
        } catch (Exception ex) {
            log.error("Error processing audio frame for session {}", sessionId, ex);
            manageCallSessionUseCase.terminateSession(sessionId, DisconnectReason.PROTOCOL_ERROR);
            return session.close(
                    CloseStatus.SERVER_ERROR.withReason("Audio frame processing failed"));
        } finally {
            NettyBufferReleaser.release(dataBuffer);
        }
    }

    private Mono<Void> processTextMessage(
            WebSocketSession session, CallSessionId sessionId, WebSocketMessage message) {
        DataBuffer dataBuffer = message.getPayload();
        DataBufferUtils.retain(dataBuffer);
        int readableBytes = dataBuffer.readableByteCount();

        if (readableBytes > AudioChunk.MAX_CHUNK_SIZE_BYTES) {
            log.warn(
                    "DoS Guard: Text frame size exceeds limit: {} bytes > {} bytes",
                    readableBytes,
                    AudioChunk.MAX_CHUNK_SIZE_BYTES);
            NettyBufferReleaser.release(dataBuffer);
            manageCallSessionUseCase.terminateSession(sessionId, DisconnectReason.PROTOCOL_ERROR);
            return session.close(new CloseStatus(1009, "Payload exceeds 64 KB limit"));
        }

        try {
            byte[] payloadBytes = new byte[readableBytes];
            dataBuffer.read(payloadBytes);
            String rawText = new String(payloadBytes, StandardCharsets.UTF_8);
            pingResponder.tryHandlePing(sessionId, session, rawText);
            return Mono.empty();
        } finally {
            NettyBufferReleaser.release(dataBuffer);
        }
    }

    private Mono<Void> closeIfGracefullyCompleted(
            WebSocketSession session, CallSessionId sessionId) {
        if (sessionRegistry.isGracefullyClosing(sessionId)) {
            log.info(
                    "Closing caller WebSocket after operator handoff completion: callId={}",
                    sessionId);
            return session.close(CloseStatus.NORMAL.withReason("Handoff completed"));
        }
        return Mono.empty();
    }

    private void handleSessionTermination(CallSessionId sessionId, SignalType signalType) {
        DisconnectReason reason =
                (signalType == SignalType.ON_ERROR)
                        ? DisconnectReason.PROTOCOL_ERROR
                        : DisconnectReason.CLIENT_HANGUP;
        try {
            manageCallSessionUseCase.terminateSession(sessionId, reason);
            log.info(
                    "WebSocket session terminated for callId: {}, signal: {}, reason: {}",
                    sessionId,
                    signalType,
                    reason);
        } catch (Exception ex) {
            log.debug(
                    "Session termination handling for callId {} finished: {}",
                    sessionId,
                    ex.getMessage());
        }
    }
}
