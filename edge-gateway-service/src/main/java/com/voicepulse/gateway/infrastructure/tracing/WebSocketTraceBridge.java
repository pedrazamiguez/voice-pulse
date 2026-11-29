package com.voicepulse.gateway.infrastructure.tracing;

import com.voicepulse.shared.model.CallSessionId;
import org.springframework.web.reactive.socket.WebSocketSession;

/**
 * Bridges reactive WebSocket handshakes and binary audio frames to distributed trace spans without
 * blocking Netty event loops.
 */
public interface WebSocketTraceBridge {

    /**
     * Extracts incoming W3C trace context from the WebSocket handshake (or starts a root span) and
     * returns a session handle.
     */
    WebSocketTraceSession startSession(WebSocketSession session, CallSessionId callId);

    /**
     * Executes {@code action} with the session trace context active and optionally samples a child
     * frame span.
     */
    void runInFrameScope(WebSocketTraceSession traceSession, long sequenceNumber, Runnable action);

    /** Ends the session trace span when the WebSocket disconnects. */
    void closeSession(WebSocketTraceSession traceSession);
}
