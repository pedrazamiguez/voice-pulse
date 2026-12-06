package com.voicepulse.gateway.domain.ports.inbound;

import com.voicepulse.shared.event.CallTelemetrySignal;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Instant;

/**
 * Driving (inbound) port for delivering real-time call state and transcript telemetry frames toward
 * connected caller Softphone WebSocket sessions.
 */
public interface DeliverCallerTelemetryUseCase {

    /**
     * Routes a {@link CallTelemetrySignal} to the active caller session when eligible.
     *
     * @param signal telemetry signal event
     */
    void deliverTelemetry(CallTelemetrySignal signal);

    /**
     * Notifies the caller session that an assigned human operator bridge has connected.
     *
     * @param sessionId caller call session identifier
     * @param operatorId connected operator identifier
     * @param connectedAt UTC timestamp when operator WebSocket attached
     */
    void notifyHandoffConnected(CallSessionId sessionId, String operatorId, Instant connectedAt);
}
