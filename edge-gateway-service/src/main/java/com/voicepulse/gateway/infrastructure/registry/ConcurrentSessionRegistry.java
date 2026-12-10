package com.voicepulse.gateway.infrastructure.registry;

import com.voicepulse.gateway.domain.model.CallSession;
import com.voicepulse.gateway.domain.ports.outbound.SessionRegistryPort;
import com.voicepulse.gateway.infrastructure.config.GatewaySessionRegistryProperties;
import com.voicepulse.gateway.infrastructure.ws.NettyBufferReleaser;
import com.voicepulse.shared.model.CallSessionId;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * Thread-safe, non-blocking in-memory registry implementing {@link SessionRegistryPort}.
 *
 * <p>Tracks active {@link CallSession} domain aggregates and manages live {@link
 * CallerWebSocketEndpoint} connections with pre-sized concurrent maps, producer-serialized sinks,
 * backpressure pause state, and deterministic Netty buffer release on overwrite, drop, and
 * teardown.
 */
@Slf4j
@Component
public final class ConcurrentSessionRegistry implements SessionRegistryPort {

    public static final int DEFAULT_BUFFER_CAPACITY = 8192;
    private static final int DEFAULT_INITIAL_CAPACITY = 1024;

    private final int bufferCapacity;
    private final ConcurrentHashMap<CallSessionId, CallSession> callSessions;
    private final ConcurrentHashMap<CallSessionId, CallerWebSocketEndpoint> endpoints;

    public ConcurrentSessionRegistry() {
        this(DEFAULT_BUFFER_CAPACITY, DEFAULT_INITIAL_CAPACITY);
    }

    public ConcurrentSessionRegistry(int bufferCapacity) {
        this(bufferCapacity, DEFAULT_INITIAL_CAPACITY);
    }

    @Autowired
    public ConcurrentSessionRegistry(GatewaySessionRegistryProperties properties) {
        this(
                Objects.requireNonNull(properties, "properties cannot be null")
                        .outboundBufferCapacity(),
                properties.initialCapacity());
    }

    public ConcurrentSessionRegistry(int bufferCapacity, int initialCapacity) {
        if (bufferCapacity <= 0) {
            throw new IllegalArgumentException(
                    "bufferCapacity must be strictly positive, was: " + bufferCapacity);
        }
        if (initialCapacity <= 0) {
            throw new IllegalArgumentException(
                    "initialCapacity must be strictly positive, was: " + initialCapacity);
        }
        this.bufferCapacity = bufferCapacity;
        this.callSessions = new ConcurrentHashMap<>(initialCapacity);
        this.endpoints = new ConcurrentHashMap<>(initialCapacity);
    }

    public int getBufferCapacity() {
        return bufferCapacity;
    }

    // --- Domain SessionRegistryPort Implementation ---

    @Override
    public void save(CallSession session) {
        Objects.requireNonNull(session, "session cannot be null");
        callSessions.put(session.id(), session);
    }

    @Override
    public Optional<CallSession> findById(CallSessionId sessionId) {
        validateSessionId(sessionId);
        return Optional.ofNullable(callSessions.get(sessionId));
    }

    @Override
    public void remove(CallSessionId sessionId) {
        validateSessionId(sessionId);
        callSessions.remove(sessionId);
        unregisterSession(sessionId);
    }

    @Override
    public boolean exists(CallSessionId sessionId) {
        validateSessionId(sessionId);
        return callSessions.containsKey(sessionId);
    }

    @Override
    public int activeSessionCount() {
        return callSessions.size();
    }

    // --- Outbound WebSocket Transport Registry ---

    /**
     * Registers an active WebSocket session and creates a dedicated bounded outbound endpoint,
     * draining any previously registered endpoint on reconnect to prevent Netty buffer leaks.
     *
     * @param sessionId call identifier
     * @param session live WebSocket session
     * @return outbound flux of WebSocket messages to pass to {@link WebSocketSession#send}
     */
    public Flux<WebSocketMessage> registerSession(
            CallSessionId sessionId, WebSocketSession session) {
        validateSessionId(sessionId);
        Objects.requireNonNull(session, "session cannot be null");

        CallerWebSocketEndpoint endpoint =
                new CallerWebSocketEndpoint(sessionId, session, bufferCapacity);
        CallerWebSocketEndpoint previous = endpoints.put(sessionId, endpoint);
        if (previous != null) {
            previous.drainAndComplete();
        }

        log.debug("Registered WebSocket session for callId: {}", sessionId);
        return endpoint.outboundFlux();
    }

    /**
     * Gracefully completes the caller WebSocket stream (normal close) without removing the
     * endpoint, so the handler can observe {@link #isGracefullyClosing}.
     *
     * @param sessionId call identifier
     */
    public void completeGracefully(CallSessionId sessionId) {
        validateSessionId(sessionId);
        CallerWebSocketEndpoint endpoint = endpoints.get(sessionId);
        if (endpoint != null) {
            endpoint.completeGracefully();
        }
    }

    /**
     * Unregisters the WebSocket session, purges queued outbound messages, and completes its sink.
     *
     * @param sessionId call identifier
     */
    public void unregisterSession(CallSessionId sessionId) {
        validateSessionId(sessionId);

        CallerWebSocketEndpoint removed = endpoints.remove(sessionId);
        if (removed != null) {
            removed.drainAndComplete();
            log.debug("Unregistered WebSocket session for callId: {}", sessionId);
        }
    }

    /**
     * Purges and releases all queued outbound messages for the specified call session.
     *
     * <p>Ensures zero direct memory leaks by safely releasing underlying Netty buffers.
     *
     * @param sessionId call identifier
     * @return number of purged messages
     */
    public int purgeOutboundBuffer(CallSessionId sessionId) {
        validateSessionId(sessionId);
        CallerWebSocketEndpoint endpoint = endpoints.get(sessionId);
        if (endpoint == null) {
            return 0;
        }
        int purgedCount = endpoint.purgeOutboundBuffer();
        log.debug("Purged {} queued outbound messages for callId: {}", purgedCount, sessionId);
        return purgedCount;
    }

    /**
     * Retrieves the active WebSocket session for a call session ID.
     *
     * @param sessionId call identifier
     * @return Optional containing the session if present and active
     */
    public Optional<WebSocketSession> getSession(CallSessionId sessionId) {
        validateSessionId(sessionId);
        CallerWebSocketEndpoint endpoint = endpoints.get(sessionId);
        return endpoint != null ? Optional.of(endpoint.session()) : Optional.empty();
    }

    /**
     * Emits a message to the outbound sink associated with the given session ID.
     *
     * @param sessionId call identifier
     * @param message WebSocket message to emit
     * @return true if successfully queued, false otherwise
     */
    public boolean emitMessage(CallSessionId sessionId, WebSocketMessage message) {
        validateSessionId(sessionId);
        Objects.requireNonNull(message, "message cannot be null");
        return emitToEndpoint(
                sessionId, message, endpoint -> endpoint.tryEmitNext(message), "emit");
    }

    /**
     * Pauses inbound ingestion, purges stale queued outbound frames, emits a terminal message, and
     * completes the outbound sink without discarding the final message.
     *
     * @param sessionId call identifier
     * @param message final WebSocket message to deliver before closing
     * @return true if the final message was queued and sink completed, false otherwise
     */
    public boolean emitFinalMessageAndComplete(CallSessionId sessionId, WebSocketMessage message) {
        validateSessionId(sessionId);
        Objects.requireNonNull(message, "message cannot be null");
        return emitToEndpoint(
                sessionId,
                message,
                endpoint -> endpoint.tryEmitFinalAndComplete(message),
                "emit final");
    }

    /**
     * Returns whether the given call session endpoint is gracefully closing after a terminal
     * signal.
     *
     * @param sessionId call identifier
     * @return true if gracefully closing, false otherwise
     */
    public boolean isGracefullyClosing(CallSessionId sessionId) {
        validateSessionId(sessionId);
        CallerWebSocketEndpoint endpoint = endpoints.get(sessionId);
        return endpoint != null && endpoint.isGracefullyClosing();
    }

    private boolean emitToEndpoint(
            CallSessionId sessionId,
            WebSocketMessage message,
            Function<CallerWebSocketEndpoint, Sinks.EmitResult> emitter,
            String actionLabel) {
        CallerWebSocketEndpoint endpoint = endpoints.get(sessionId);
        if (endpoint == null) {
            NettyBufferReleaser.release(message);
            return false;
        }

        Sinks.EmitResult result = emitter.apply(endpoint);
        if (result.isFailure()) {
            log.warn(
                    "Failed to {} outbound message for callId {}: emitResult={}",
                    actionLabel,
                    sessionId,
                    result);
            NettyBufferReleaser.release(message);
            return false;
        }

        return true;
    }

    /**
     * Updates the backpressure pause state for an active session endpoint.
     *
     * @param sessionId call identifier
     * @param paused true to pause inbound audio ingestion, false to resume
     */
    public void setBackpressurePaused(CallSessionId sessionId, boolean paused) {
        validateSessionId(sessionId);
        CallerWebSocketEndpoint endpoint = endpoints.get(sessionId);
        if (endpoint != null) {
            endpoint.setBackpressurePaused(paused);
        }
    }

    /**
     * Returns whether the given call session is currently paused due to downstream backpressure.
     *
     * @param sessionId call identifier
     * @return true if paused, false otherwise
     */
    public boolean isBackpressurePaused(CallSessionId sessionId) {
        validateSessionId(sessionId);
        CallerWebSocketEndpoint endpoint = endpoints.get(sessionId);
        return endpoint != null && endpoint.isBackpressurePaused();
    }

    /**
     * Checks if a live WebSocket session is registered for the given ID.
     *
     * @param sessionId call identifier
     * @return true if registered, false otherwise
     */
    public boolean hasWebSocketSession(CallSessionId sessionId) {
        validateSessionId(sessionId);
        return endpoints.containsKey(sessionId);
    }

    /**
     * Returns the count of currently registered WebSocket sessions.
     *
     * @return active WebSocket session count
     */
    public int activeWebSocketSessionCount() {
        return endpoints.size();
    }

    private void validateSessionId(CallSessionId sessionId) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
    }
}
