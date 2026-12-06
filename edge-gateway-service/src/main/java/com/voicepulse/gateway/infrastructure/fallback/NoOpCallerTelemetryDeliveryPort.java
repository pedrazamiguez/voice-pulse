package com.voicepulse.gateway.infrastructure.fallback;

import com.voicepulse.gateway.domain.ports.outbound.CallerTelemetryDeliveryPort;
import com.voicepulse.shared.event.CallTelemetrySignal;
import com.voicepulse.shared.model.CallSessionId;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

/**
 * GoF Null Object Pattern fallback for {@link CallerTelemetryDeliveryPort} active when no concrete
 * WebSocket telemetry adapter is present in the application context.
 */
@Slf4j
@Fallback
@Component
public class NoOpCallerTelemetryDeliveryPort implements CallerTelemetryDeliveryPort {

    @Override
    public boolean deliverTelemetry(CallSessionId sessionId, CallTelemetrySignal signal) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        Objects.requireNonNull(signal, "signal cannot be null");
        log.debug(
                "NoOp CallerTelemetryDeliveryPort ignoring telemetry signal: callId={}, type={}",
                sessionId,
                signal.telemetryType());
        return false;
    }
}
