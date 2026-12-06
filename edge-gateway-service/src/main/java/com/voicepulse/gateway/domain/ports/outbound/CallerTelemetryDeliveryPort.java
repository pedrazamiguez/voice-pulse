package com.voicepulse.gateway.domain.ports.outbound;

import com.voicepulse.shared.event.CallTelemetrySignal;
import com.voicepulse.shared.model.CallSessionId;

/** Driven (outbound) port for delivering caller telemetry frames over the active edge transport. */
public interface CallerTelemetryDeliveryPort {

    /**
     * Delivers a {@link CallTelemetrySignal} to the active caller transport endpoint.
     *
     * @param sessionId caller call session identifier
     * @param signal telemetry signal to emit
     * @return {@code true} if the telemetry frame was accepted for delivery, {@code false}
     *     otherwise
     */
    boolean deliverTelemetry(CallSessionId sessionId, CallTelemetrySignal signal);
}
