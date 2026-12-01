package com.voicepulse.gateway.domain.ports.outbound;

import com.voicepulse.shared.model.CallSessionId;

/**
 * Driven (outbound) SPI port for propagating downstream backpressure state to active transport
 * endpoints.
 */
public interface SessionBackpressurePort {

    /**
     * Updates the backpressure pause state for the given call session.
     *
     * @param sessionId call session identifier
     * @param pauseRequested true to pause outbound delivery, false to resume
     * @param bufferFillRatioPercent downstream buffer fill ratio (0-100)
     */
    void updateBackpressure(
            CallSessionId sessionId, boolean pauseRequested, int bufferFillRatioPercent);

    /**
     * Checks whether outbound delivery for the given call session is currently paused by
     * backpressure.
     *
     * @param sessionId call session identifier
     * @return true if paused, false otherwise
     */
    boolean isPaused(CallSessionId sessionId);
}
