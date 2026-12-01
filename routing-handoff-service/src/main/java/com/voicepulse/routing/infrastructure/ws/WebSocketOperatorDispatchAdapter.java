package com.voicepulse.routing.infrastructure.ws;

import com.voicepulse.routing.domain.model.HandoffAssignment;
import com.voicepulse.routing.domain.model.HandoffLifecycleState;
import com.voicepulse.routing.domain.model.SkillGroup;
import com.voicepulse.routing.domain.ports.outbound.OperatorDispatchPort;
import com.voicepulse.routing.infrastructure.metrics.OperatorPresenceMetricsRegistry;
import com.voicepulse.routing.infrastructure.ws.config.OperatorConsoleProperties;
import com.voicepulse.routing.infrastructure.ws.dto.HandoffStateDto;
import com.voicepulse.routing.infrastructure.ws.dto.OperatorAssignmentPayloadDto;
import com.voicepulse.routing.infrastructure.ws.dto.OperatorWsMessage;
import com.voicepulse.routing.infrastructure.ws.mapper.OperatorConsoleMapper;
import com.voicepulse.routing.infrastructure.ws.mapper.TranscriptContextExtractor;
import com.voicepulse.shared.event.TicketFormFilledEvent;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Outbound reactive WebSocket adapter implementing {@link OperatorDispatchPort}.
 *
 * <p>Pushes pre-populated disruption ticket assignments, queue depth metrics, and handoff lifecycle
 * state updates to connected Operator Web Console sessions via {@link
 * OperatorConsoleSessionRegistry}.
 */
@Slf4j
@Component
public class WebSocketOperatorDispatchAdapter implements OperatorDispatchPort {

    private final OperatorConsoleSessionRegistry sessionRegistry;
    private final OperatorConsoleMapper mapper;
    private final TranscriptContextExtractor transcriptContextExtractor;
    private final OperatorConsoleProperties consoleProperties;
    private final Clock clock;
    private final OperatorPresenceMetricsRegistry metricsRegistry;
    private final Timer wsPushTimer;

    private final ConcurrentHashMap<String, Long> latestQueueDepths = new ConcurrentHashMap<>();

    /** Creates an adapter instance without optional Micrometer registries (for unit testing). */
    public WebSocketOperatorDispatchAdapter(
            OperatorConsoleSessionRegistry sessionRegistry,
            OperatorConsoleMapper mapper,
            TranscriptContextExtractor transcriptContextExtractor,
            OperatorConsoleProperties consoleProperties,
            Clock clock) {
        this.sessionRegistry = Objects.requireNonNull(sessionRegistry);
        this.mapper = Objects.requireNonNull(mapper);
        this.transcriptContextExtractor = Objects.requireNonNull(transcriptContextExtractor);
        this.consoleProperties = Objects.requireNonNull(consoleProperties);
        this.clock = Objects.requireNonNull(clock);
        this.metricsRegistry = null;
        this.wsPushTimer = null;
    }

    /** Creates an adapter instance with optional Micrometer and presence metrics registries. */
    @Autowired
    public WebSocketOperatorDispatchAdapter(
            OperatorConsoleSessionRegistry sessionRegistry,
            OperatorConsoleMapper mapper,
            TranscriptContextExtractor transcriptContextExtractor,
            OperatorConsoleProperties consoleProperties,
            Clock clock,
            ObjectProvider<OperatorPresenceMetricsRegistry> metricsRegistryProvider,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this.sessionRegistry = Objects.requireNonNull(sessionRegistry);
        this.mapper = Objects.requireNonNull(mapper);
        this.transcriptContextExtractor = Objects.requireNonNull(transcriptContextExtractor);
        this.consoleProperties = Objects.requireNonNull(consoleProperties);
        this.clock = Objects.requireNonNull(clock);
        this.metricsRegistry = metricsRegistryProvider.getIfAvailable();
        MeterRegistry registry = meterRegistryProvider.getIfAvailable();
        this.wsPushTimer =
                (registry != null)
                        ? Timer.builder("voicepulse_handoff_dispatch_seconds")
                                .description("Time to dispatch ticket assignment to operator UI")
                                .tag("stage", "ws_push")
                                .register(registry)
                        : null;
    }

    @Override
    public void pushAssignment(HandoffAssignment assignment, TicketFormFilledEvent ticketEvent) {
        Objects.requireNonNull(assignment, "assignment cannot be null");
        Objects.requireNonNull(ticketEvent, "ticketEvent cannot be null");

        long startNanos = System.nanoTime();
        try {
            OperatorAssignmentPayloadDto payload =
                    mapper.toAssignmentPayload(
                            assignment, ticketEvent, consoleProperties, transcriptContextExtractor);
            sessionRegistry.cacheActiveAssignment(assignment.operatorId(), payload);

            OperatorWsMessage message =
                    new OperatorWsMessage.AssignmentPushedMessage(payload, clock.instant());
            sessionRegistry.sendToOperator(assignment.operatorId(), message);

            log.info(
                    "Dispatched assignment to Operator Web Console: operatorId={}, callId={},"
                            + " ticketId={}, skillGroup={}, activeConnections={}",
                    assignment.operatorId(),
                    assignment.callId(),
                    assignment.ticketId(),
                    assignment.skillGroup(),
                    sessionRegistry.activeConnectionCount(assignment.operatorId()));
        } finally {
            if (wsPushTimer != null) {
                wsPushTimer.record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
            }
        }
    }

    @Override
    public void broadcastQueueMetrics(SkillGroup skillGroup, long queueDepth) {
        Objects.requireNonNull(skillGroup, "skillGroup cannot be null");
        long normalizedDepth = Math.max(0L, queueDepth);
        latestQueueDepths.put(skillGroup.name(), normalizedDepth);
        if (metricsRegistry != null) {
            metricsRegistry.updateQueueDepth(skillGroup, normalizedDepth);
        }

        OperatorWsMessage message =
                new OperatorWsMessage.QueueMetricsMessage(
                        skillGroup.name(),
                        normalizedDepth,
                        Map.copyOf(latestQueueDepths),
                        clock.instant());
        sessionRegistry.broadcast(message);

        log.debug(
                "Broadcasted queue metrics to Operator Web Consoles: skillGroup={}, depth={},"
                        + " totalConnections={}",
                skillGroup,
                normalizedDepth,
                sessionRegistry.totalActiveConnections());
    }

    @Override
    public void notifyHandoffStateChanged(HandoffLifecycleState state) {
        Objects.requireNonNull(state, "state cannot be null");
        HandoffStateDto stateDto = mapper.toHandoffStateDto(state, consoleProperties);
        OperatorWsMessage message =
                new OperatorWsMessage.HandoffStateChangedMessage(stateDto, clock.instant());

        switch (state) {
            case HandoffLifecycleState.Assigned assigned ->
                    sessionRegistry.sendToOperator(assigned.operatorId(), message);
            case HandoffLifecycleState.AudioBridged bridged ->
                    sessionRegistry.sendToOperator(bridged.operatorId(), message);
            case HandoffLifecycleState.Completed completed -> {
                sessionRegistry.evictActiveAssignment(completed.operatorId(), completed.callId());
                sessionRegistry.sendToOperator(completed.operatorId(), message);
            }
            case HandoffLifecycleState.Queued queued -> {
                log.debug("Broadcasted queued handoff state: callId={}", queued.callId());
                sessionRegistry.broadcast(message);
            }
            case HandoffLifecycleState.Abandoned abandoned -> {
                sessionRegistry.evictActiveAssignmentByCallId(abandoned.callId());
                sessionRegistry.broadcast(message);
            }
            default ->
                    throw new IllegalStateException("Unexpected HandoffLifecycleState: " + state);
        }
    }
}
