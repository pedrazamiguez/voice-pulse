package com.voicepulse.gateway.infrastructure.ws;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.voicepulse.shared.event.CallTelemetrySignal;
import java.util.Objects;

/**
 * WebSocket JSON text control frame DTO emitted to the caller Softphone UI for live state and
 * transcript captions.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CallerTelemetryWsDto(
        String type, String callId, String state, String speaker, String text, String timestamp) {

    /** Maps a {@link CallTelemetrySignal} domain envelope into its WebSocket text frame DTO. */
    public static CallerTelemetryWsDto fromSignal(CallTelemetrySignal signal) {
        Objects.requireNonNull(signal, "signal cannot be null");
        return new CallerTelemetryWsDto(
                signal.telemetryType().name(),
                signal.callId().toString(),
                signal.state(),
                signal.speaker(),
                signal.text(),
                signal.timestamp().toString());
    }
}
