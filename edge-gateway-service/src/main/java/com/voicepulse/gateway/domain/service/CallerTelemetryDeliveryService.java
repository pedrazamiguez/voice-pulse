package com.voicepulse.gateway.domain.service;

import com.voicepulse.gateway.domain.model.CallSession;
import com.voicepulse.gateway.domain.model.CallSessionState;
import com.voicepulse.gateway.domain.ports.inbound.DeliverCallerTelemetryUseCase;
import com.voicepulse.gateway.domain.ports.outbound.CallerTelemetryDeliveryPort;
import com.voicepulse.gateway.domain.ports.outbound.SessionRegistryPort;
import com.voicepulse.shared.event.CallTelemetrySignal;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Instant;
import java.util.Objects;

/**
 * Pure domain service coordinating caller telemetry delivery with exhaustive {@link
 * CallSessionState} lifecycle checks, silently suppressing telemetry for absent or disconnected
 * sessions.
 */
public class CallerTelemetryDeliveryService implements DeliverCallerTelemetryUseCase {

    private final SessionRegistryPort sessionRegistry;
    private final CallerTelemetryDeliveryPort callerTelemetryDeliveryPort;

    public CallerTelemetryDeliveryService(
            SessionRegistryPort sessionRegistry,
            CallerTelemetryDeliveryPort callerTelemetryDeliveryPort) {
        this.sessionRegistry =
                Objects.requireNonNull(sessionRegistry, "sessionRegistry cannot be null");
        this.callerTelemetryDeliveryPort =
                Objects.requireNonNull(
                        callerTelemetryDeliveryPort, "callerTelemetryDeliveryPort cannot be null");
    }

    @Override
    public void deliverTelemetry(CallTelemetrySignal signal) {
        Objects.requireNonNull(signal, "signal cannot be null");
        CallSessionId sessionId = CallSessionId.fromCallId(signal.callId());
        sessionRegistry
                .findById(sessionId)
                .ifPresent(session -> deliverIfActive(sessionId, session, signal));
    }

    @Override
    public void notifyHandoffConnected(
            CallSessionId sessionId, String operatorId, Instant connectedAt) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        Objects.requireNonNull(operatorId, "operatorId cannot be null");
        Objects.requireNonNull(connectedAt, "connectedAt cannot be null");

        CallTelemetrySignal signal =
                CallTelemetrySignal.handoffConnected(
                        sessionId.toCallId(), 0L, connectedAt, operatorId);
        deliverTelemetry(signal);
    }

    private void deliverIfActive(
            CallSessionId sessionId, CallSession session, CallTelemetrySignal signal) {
        switch (session.state()) {
            case CallSessionState.Connected ignored ->
                    callerTelemetryDeliveryPort.deliverTelemetry(sessionId, signal);
            case CallSessionState.Streaming ignored ->
                    callerTelemetryDeliveryPort.deliverTelemetry(sessionId, signal);
            case CallSessionState.Bridged ignored ->
                    callerTelemetryDeliveryPort.deliverTelemetry(sessionId, signal);
            case CallSessionState.Disconnected ignored -> {
                // Suppress telemetry cleanly once session has disconnected
            }
        }
    }
}
