package com.voicepulse.routing.infrastructure.metrics;

import com.voicepulse.routing.domain.model.SkillGroup;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * Micrometer {@link MeterBinder} maintaining non-blocking atomic gauges for active operators and
 * routing queue depths per {@link SkillGroup}.
 */
@Component
public class OperatorPresenceMetricsRegistry implements MeterBinder {

    private final Map<SkillGroup, AtomicInteger> activeOperatorsBySkill =
            new EnumMap<>(SkillGroup.class);
    private final Map<SkillGroup, AtomicLong> queueDepthBySkill = new EnumMap<>(SkillGroup.class);

    /** Initializes atomic gauge backing holders for all skill groups. */
    public OperatorPresenceMetricsRegistry() {
        for (SkillGroup skillGroup : SkillGroup.values()) {
            activeOperatorsBySkill.put(skillGroup, new AtomicInteger(0));
            queueDepthBySkill.put(skillGroup, new AtomicLong(0L));
        }
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Objects.requireNonNull(registry, "registry must not be null");
        for (SkillGroup skillGroup : SkillGroup.values()) {
            Gauge.builder(
                            "voicepulse_active_operators",
                            activeOperatorsBySkill.get(skillGroup),
                            AtomicInteger::get)
                    .description("Available operators per skill group")
                    .tag("skill", skillGroup.name())
                    .register(registry);

            Gauge.builder(
                            "voicepulse_routing_queue_depth",
                            queueDepthBySkill.get(skillGroup),
                            AtomicLong::get)
                    .description("Current routing queue depth per skill group")
                    .tag("skill", skillGroup.name())
                    .register(registry);
        }
    }

    /**
     * Updates the cached active operator count for the given skill group.
     *
     * @param skillGroup target skill group
     * @param count active operator count
     */
    public void updateActiveOperators(SkillGroup skillGroup, int count) {
        Objects.requireNonNull(skillGroup, "skillGroup cannot be null");
        activeOperatorsBySkill.get(skillGroup).set(Math.max(0, count));
    }

    /**
     * Updates the cached routing queue depth for the given skill group.
     *
     * @param skillGroup target skill group
     * @param depth queue depth
     */
    public void updateQueueDepth(SkillGroup skillGroup, long depth) {
        Objects.requireNonNull(skillGroup, "skillGroup cannot be null");
        queueDepthBySkill.get(skillGroup).set(Math.max(0L, depth));
    }

    /** Returns the current cached active operator count for the given skill group. */
    public int getActiveOperators(SkillGroup skillGroup) {
        Objects.requireNonNull(skillGroup, "skillGroup cannot be null");
        return activeOperatorsBySkill.get(skillGroup).get();
    }

    /** Returns the current cached routing queue depth for the given skill group. */
    public long getQueueDepth(SkillGroup skillGroup) {
        Objects.requireNonNull(skillGroup, "skillGroup cannot be null");
        return queueDepthBySkill.get(skillGroup).get();
    }
}
