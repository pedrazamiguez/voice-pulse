package com.voicepulse.gateway.domain.service;

import com.voicepulse.gateway.domain.exception.CallSessionNotFoundException;
import com.voicepulse.gateway.domain.ports.inbound.ApplyBackpressureUseCase;
import com.voicepulse.gateway.domain.ports.outbound.SessionBackpressurePort;
import com.voicepulse.gateway.domain.ports.outbound.SessionRegistryPort;
import com.voicepulse.shared.model.CallSessionId;
import java.util.Objects;

/**
 * Pure domain service coordinating downstream backpressure signals against active call sessions.
 *
 * <p>Validates fill ratio invariants and session existence before delegating to {@link
 * SessionBackpressurePort}.
 */
public class BackpressureControlService implements ApplyBackpressureUseCase {

    private final SessionRegistryPort sessionRegistry;
    private final SessionBackpressurePort sessionBackpressurePort;

    public BackpressureControlService(
            SessionRegistryPort sessionRegistry, SessionBackpressurePort sessionBackpressurePort) {
        this.sessionRegistry =
                Objects.requireNonNull(sessionRegistry, "sessionRegistry cannot be null");
        this.sessionBackpressurePort =
                Objects.requireNonNull(
                        sessionBackpressurePort, "sessionBackpressurePort cannot be null");
    }

    @Override
    public void applyBackpressure(
            CallSessionId sessionId, boolean pauseRequested, int bufferFillRatioPercent) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        if (bufferFillRatioPercent < 0 || bufferFillRatioPercent > 100) {
            throw new IllegalArgumentException(
                    "bufferFillRatioPercent must be between 0 and 100: " + bufferFillRatioPercent);
        }
        if (sessionRegistry.findById(sessionId).isEmpty()) {
            throw new CallSessionNotFoundException(sessionId);
        }
        sessionBackpressurePort.updateBackpressure(
                sessionId, pauseRequested, bufferFillRatioPercent);
    }
}
