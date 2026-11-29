package com.voicepulse.routing.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.instancio.Select.field;
import static org.mockito.Mockito.when;

import com.voicepulse.routing.domain.model.OperatorAvailabilityStatus;
import com.voicepulse.routing.domain.model.OperatorPresence;
import com.voicepulse.routing.domain.model.SkillGroup;
import com.voicepulse.routing.domain.ports.outbound.OperatorPresencePort;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.instancio.Instancio;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

@ExtendWith(MockitoExtension.class)
@DisplayName("OperatorPresenceMetricsRefresher Unit Tests")
class OperatorPresenceMetricsRefresherTest {

    @Mock private ObjectProvider<OperatorPresencePort> presencePortProvider;
    @Mock private OperatorPresencePort presencePort;

    @Test
    @DisplayName("refreshOnce updates active operator gauges for every SkillGroup")
    void refreshOnce_updatesAllSkillGroupGauges() {
        OperatorPresence op1 = createAvailableOperator();
        OperatorPresence op2 = createAvailableOperator();
        OperatorPresence op3 = createAvailableOperator();

        when(presencePortProvider.getIfAvailable()).thenReturn(presencePort);
        when(presencePort.findAvailableBySkillGroup(SkillGroup.DISRUPTION_DESK_GOLD))
                .thenReturn(List.of(op1));
        when(presencePort.findAvailableBySkillGroup(SkillGroup.DISRUPTION_DESK_ACCESSIBILITY))
                .thenReturn(List.of());
        when(presencePort.findAvailableBySkillGroup(SkillGroup.DISRUPTION_DESK_PRIORITY))
                .thenReturn(List.of(op2, op3));
        when(presencePort.findAvailableBySkillGroup(SkillGroup.DISRUPTION_DESK_STANDARD))
                .thenReturn(List.of());

        OperatorPresenceMetricsRegistry registry = new OperatorPresenceMetricsRegistry();
        OperatorPresenceMetricsRefresher refresher =
                new OperatorPresenceMetricsRefresher(
                        presencePortProvider,
                        registry,
                        new RoutingObservabilityProperties(Duration.ofSeconds(5)));

        refresher.refreshOnce();

        assertThat(registry.getActiveOperators(SkillGroup.DISRUPTION_DESK_GOLD)).isEqualTo(1);
        assertThat(registry.getActiveOperators(SkillGroup.DISRUPTION_DESK_ACCESSIBILITY)).isZero();
        assertThat(registry.getActiveOperators(SkillGroup.DISRUPTION_DESK_PRIORITY)).isEqualTo(2);
        assertThat(registry.getActiveOperators(SkillGroup.DISRUPTION_DESK_STANDARD)).isZero();
    }

    private OperatorPresence createAvailableOperator() {
        return Instancio.of(OperatorPresence.class)
                .set(field(OperatorPresence::status), OperatorAvailabilityStatus.AVAILABLE)
                .set(field(OperatorPresence::activeCallId), Optional.empty())
                .create();
    }
}
