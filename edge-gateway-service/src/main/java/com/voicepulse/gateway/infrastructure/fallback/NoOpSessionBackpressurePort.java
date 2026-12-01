package com.voicepulse.gateway.infrastructure.fallback;

import com.voicepulse.gateway.domain.ports.outbound.SessionBackpressurePort;
import com.voicepulse.shared.model.CallSessionId;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

/**
 * GoF Null Object Pattern fallback for {@link SessionBackpressurePort} when no transport-level
 * backpressure adapter is active.
 */
@Slf4j
@Component
@Fallback
public class NoOpSessionBackpressurePort implements SessionBackpressurePort {

    @Override
    public void updateBackpressure(
            CallSessionId sessionId, boolean pauseRequested, int bufferFillRatioPercent) {
        log.debug(
                "NoOpSessionBackpressurePort ignoring backpressure signal: callId={}, pause={},"
                        + " fillRatio={}%",
                sessionId, pauseRequested, bufferFillRatioPercent);
    }

    @Override
    public boolean isPaused(CallSessionId sessionId) {
        return false;
    }
}
