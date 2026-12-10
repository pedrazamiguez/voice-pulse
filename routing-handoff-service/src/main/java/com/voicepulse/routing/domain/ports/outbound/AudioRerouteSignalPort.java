package com.voicepulse.routing.domain.ports.outbound;

import com.voicepulse.shared.event.CallTelemetrySignal;
import com.voicepulse.shared.event.OperatorRerouteSignal;

/**
 * Driven (outbound) SPI port for emitting {@link OperatorRerouteSignal} and {@link
 * CallTelemetrySignal} control events to {@code telephony.calls.control} partitioned strictly by
 * {@code callId.toString()}.
 */
public interface AudioRerouteSignalPort {

    /**
     * Dispatches an {@link OperatorRerouteSignal} to instruct {@code edge-gateway-service} to
     * bridge caller audio to the assigned operator WebSocket.
     *
     * @param signal operator reroute control envelope
     */
    void sendRerouteSignal(OperatorRerouteSignal signal);

    /**
     * Dispatches a {@link CallTelemetrySignal} notifying {@code edge-gateway-service} that the
     * operator handoff completed so the caller Softphone can transition to {@code COMPLETED} and
     * close cleanly.
     *
     * @param signal handoff completion telemetry envelope
     */
    void sendHandoffCompletedSignal(CallTelemetrySignal signal);

    /**
     * Dispatches a {@link CallTelemetrySignal} of type {@code HANDOFF_QUEUED} so the caller
     * Softphone leaves {@code HANDOFF_READY} and reflects the queued waiting state.
     *
     * @param signal handoff queued telemetry envelope
     */
    void sendHandoffQueuedSignal(CallTelemetrySignal signal);
}
