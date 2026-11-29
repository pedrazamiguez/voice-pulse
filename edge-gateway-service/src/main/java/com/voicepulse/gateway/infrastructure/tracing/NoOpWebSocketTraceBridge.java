package com.voicepulse.gateway.infrastructure.tracing;

import com.voicepulse.shared.model.CallSessionId;
import java.util.Objects;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketSession;

/**
 * Null Object Pattern fallback for {@link WebSocketTraceBridge} when tracing is disabled or no
 * {@link io.micrometer.tracing.Tracer} bean is present.
 */
@Component
@Fallback
public final class NoOpWebSocketTraceBridge implements WebSocketTraceBridge {

    @Override
    public WebSocketTraceSession startSession(WebSocketSession session, CallSessionId callId) {
        Objects.requireNonNull(callId, "callId must not be null");
        return WebSocketTraceSession.noOp(callId);
    }

    @Override
    public void runInFrameScope(
            WebSocketTraceSession traceSession, long sequenceNumber, Runnable action) {
        Objects.requireNonNull(action, "action must not be null");
        action.run();
    }

    @Override
    public void closeSession(WebSocketTraceSession traceSession) {
        // Intentional no-op.
    }
}
