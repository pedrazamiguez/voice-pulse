package com.voicepulse.gateway.infrastructure.tracing;

import com.voicepulse.shared.model.CallSessionId;
import io.micrometer.tracing.Span;
import java.util.Objects;

/**
 * Immutable holder for a WebSocket call session's active root/server trace span.
 *
 * @param sessionSpan active Micrometer span for the WebSocket session
 * @param callId call session identifier
 */
public record WebSocketTraceSession(Span sessionSpan, CallSessionId callId) {

    public WebSocketTraceSession {
        Objects.requireNonNull(sessionSpan, "sessionSpan must not be null");
        Objects.requireNonNull(callId, "callId must not be null");
    }

    /** Creates a no-op trace session handle. */
    public static WebSocketTraceSession noOp(CallSessionId callId) {
        return new WebSocketTraceSession(Span.NOOP, callId);
    }
}
