package com.voicepulse.gateway.domain.ports.inbound;

import com.voicepulse.shared.model.CallSessionId;

/**
 * Driving (inbound) use case for applying downstream pipeline backpressure signals to an active
 * call session.
 */
public interface ApplyBackpressureUseCase {

    /**
     * Applies or clears a backpressure pause directive for the specified call session.
     *
     * @param sessionId identifier of the call session
     * @param pauseRequested true to pause outbound streaming, false to resume
     * @param bufferFillRatioPercent downstream buffer fill percentage (0-100)
     */
    void applyBackpressure(
            CallSessionId sessionId, boolean pauseRequested, int bufferFillRatioPercent);
}
