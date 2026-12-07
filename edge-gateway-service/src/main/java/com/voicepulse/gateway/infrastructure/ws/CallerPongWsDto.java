package com.voicepulse.gateway.infrastructure.ws;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.voicepulse.shared.model.CallSessionId;
import java.util.Objects;

/**
 * Outbound WebSocket JSON text frame DTO emitted to the caller Softphone in response to a {@code
 * PING} control probe.
 *
 * @param type control response discriminator ({@code "PONG"})
 * @param callId call session UUID string
 * @param ts echoed client timestamp from {@link CallerPingCommand}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CallerPongWsDto(String type, String callId, Double ts) {

    /**
     * Builds a {@code PONG} DTO echoing the client's probe timestamp for the specified session.
     *
     * @param sessionId active caller session identifier
     * @param clientTs optional client timestamp to echo
     * @return immutable {@link CallerPongWsDto}
     */
    public static CallerPongWsDto pong(CallSessionId sessionId, Double clientTs) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        return new CallerPongWsDto("PONG", sessionId.toString(), clientTs);
    }
}
