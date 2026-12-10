package com.voicepulse.routing.infrastructure.ws;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.routing.domain.model.OperatorAvailabilityStatus;
import com.voicepulse.routing.domain.model.OperatorId;
import com.voicepulse.routing.domain.model.OperatorPresence;
import com.voicepulse.routing.domain.model.SkillGroup;
import com.voicepulse.routing.infrastructure.ws.dto.OperatorWsMessage;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("HeartbeatOutcomeHandler Tests")
class HeartbeatOutcomeHandlerTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private final HeartbeatOutcomeHandler handler = new HeartbeatOutcomeHandler();
    private final OperatorId operatorId = OperatorId.fromString("op-alex-1");

    @Test
    @DisplayName("Refreshed presence yields PONG")
    void refreshedYieldsPong() {
        OperatorPresence presence =
                new OperatorPresence(
                        operatorId,
                        "Alex",
                        OperatorAvailabilityStatus.AVAILABLE,
                        Set.of(SkillGroup.DISRUPTION_DESK_GOLD),
                        Optional.empty(),
                        NOW);

        OperatorWsMessage message = handler.toResponse(operatorId, Optional.of(presence), NOW);

        assertThat(message).isInstanceOf(OperatorWsMessage.PongMessage.class);
    }

    @Test
    @DisplayName("Absent presence yields PRESENCE_EXPIRED instead of PONG")
    void absentYieldsPresenceExpired() {
        OperatorWsMessage message = handler.toResponse(operatorId, Optional.empty(), NOW);

        assertThat(message)
                .isEqualTo(
                        new OperatorWsMessage.PresenceExpiredMessage(
                                "op-alex-1", "PRESENCE_EXPIRED", NOW));
    }
}
