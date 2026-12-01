package com.voicepulse.routing.infrastructure.metrics;

import com.voicepulse.routing.domain.model.SkillGroup;
import com.voicepulse.routing.domain.ports.outbound.OperatorPresencePort;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.atomic.AtomicReference;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

/**
 * Reactive background refresher polling {@link OperatorPresencePort} off the Netty event loop and
 * updating {@link OperatorPresenceMetricsRegistry} gauges.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OperatorPresenceMetricsRefresher {

    private final @NonNull ObjectProvider<OperatorPresencePort> presencePortProvider;
    private final @NonNull OperatorPresenceMetricsRegistry metricsRegistry;
    private final @NonNull RoutingObservabilityProperties properties;
    private final AtomicReference<Disposable> subscription = new AtomicReference<>();

    /** Starts the reactive periodic refresh loop on boundedElastic. */
    @PostConstruct
    public void start() {
        Disposable disposable =
                Flux.interval(properties.metricsRefreshInterval(), Schedulers.boundedElastic())
                        .subscribe(
                                tick -> refreshOnce(),
                                error ->
                                        log.warn(
                                                "Operator presence metrics refresh loop failed",
                                                error));
        Disposable previous = subscription.getAndSet(disposable);
        if (previous != null) {
            previous.dispose();
        }
    }

    /** Stops the reactive periodic refresh loop on shutdown. */
    @PreDestroy
    public void stop() {
        Disposable current = subscription.getAndSet(null);
        if (current != null) {
            current.dispose();
        }
    }

    /** Executes a single non-throwing refresh across all skill groups. */
    public void refreshOnce() {
        OperatorPresencePort presencePort = presencePortProvider.getIfAvailable();
        if (presencePort == null) {
            return;
        }
        for (SkillGroup skillGroup : SkillGroup.values()) {
            try {
                int availableCount = presencePort.findAvailableBySkillGroup(skillGroup).size();
                metricsRegistry.updateActiveOperators(skillGroup, availableCount);
            } catch (RuntimeException ex) {
                log.debug(
                        "Skipping operator presence gauge refresh for skill={} due to error: {}",
                        skillGroup,
                        ex.getMessage());
            }
        }
    }
}
