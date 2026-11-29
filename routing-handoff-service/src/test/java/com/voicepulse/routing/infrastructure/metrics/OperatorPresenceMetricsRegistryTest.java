package com.voicepulse.routing.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.routing.domain.model.SkillGroup;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("OperatorPresenceMetricsRegistry Unit Tests")
class OperatorPresenceMetricsRegistryTest {

    @Test
    @DisplayName("Binds and updates active operator and routing queue depth gauges per skill")
    void bindTo_registersAndUpdatesGaugesPerSkill() {
        OperatorPresenceMetricsRegistry registry = new OperatorPresenceMetricsRegistry();
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        registry.bindTo(meterRegistry);

        registry.updateActiveOperators(SkillGroup.DISRUPTION_DESK_GOLD, 4);
        registry.updateQueueDepth(SkillGroup.DISRUPTION_DESK_GOLD, 12L);

        Gauge activeOperators =
                meterRegistry
                        .find("voicepulse_active_operators")
                        .tag("skill", SkillGroup.DISRUPTION_DESK_GOLD.name())
                        .gauge();
        Gauge queueDepth =
                meterRegistry
                        .find("voicepulse_routing_queue_depth")
                        .tag("skill", SkillGroup.DISRUPTION_DESK_GOLD.name())
                        .gauge();

        assertThat(activeOperators).isNotNull();
        assertThat(activeOperators.value()).isEqualTo(4.0);
        assertThat(queueDepth).isNotNull();
        assertThat(queueDepth.value()).isEqualTo(12.0);
    }
}
