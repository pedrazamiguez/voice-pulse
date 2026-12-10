package com.voicepulse.routing.infrastructure.ws;

import com.voicepulse.routing.domain.model.OperatorId;
import com.voicepulse.routing.domain.model.OperatorPresence;
import com.voicepulse.routing.infrastructure.ws.dto.OperatorWsMessage;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Maps the outcome of an operator heartbeat refresh to a console response frame so an expired or
 * absent Redis presence is surfaced as {@code PRESENCE_EXPIRED} rather than masked by {@code PONG}.
 */
@Component
public class HeartbeatOutcomeHandler {

    static final String REASON_PRESENCE_EXPIRED = "PRESENCE_EXPIRED";

    /** Returns PONG when presence was refreshed, otherwise a PRESENCE_EXPIRED notification. */
    public OperatorWsMessage toResponse(
            OperatorId operatorId, Optional<OperatorPresence> refreshed, Instant now) {
        Objects.requireNonNull(operatorId, "operatorId cannot be null");
        Objects.requireNonNull(now, "now cannot be null");
        if (refreshed.isPresent()) {
            return new OperatorWsMessage.PongMessage(operatorId.value(), now);
        }
        return new OperatorWsMessage.PresenceExpiredMessage(
                operatorId.value(), REASON_PRESENCE_EXPIRED, now);
    }
}
