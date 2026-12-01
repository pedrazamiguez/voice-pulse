package com.voicepulse.gateway.infrastructure.ws;

import com.voicepulse.gateway.domain.ports.outbound.SessionBackpressurePort;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.shared.model.CallSessionId;
import java.util.Objects;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Secondary adapter implementing {@link SessionBackpressurePort} by toggling per-session
 * backpressure pause state inside {@link ConcurrentSessionRegistry}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebSocketBackpressureAdapter implements SessionBackpressurePort {

    private final @NonNull ConcurrentSessionRegistry sessionRegistry;

    @Override
    public void updateBackpressure(
            CallSessionId sessionId, boolean pauseRequested, int bufferFillRatioPercent) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        sessionRegistry.setBackpressurePaused(sessionId, pauseRequested);
        log.debug(
                "Updated WebSocket backpressure state: callId={}, paused={}, fillRatio={}%",
                sessionId, pauseRequested, bufferFillRatioPercent);
    }

    @Override
    public boolean isPaused(CallSessionId sessionId) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        return sessionRegistry.isBackpressurePaused(sessionId);
    }
}
