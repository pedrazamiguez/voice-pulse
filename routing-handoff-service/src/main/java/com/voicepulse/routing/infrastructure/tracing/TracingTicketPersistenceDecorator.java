package com.voicepulse.routing.infrastructure.tracing;

import com.voicepulse.routing.domain.model.CompletedTicketSummary;
import com.voicepulse.routing.domain.model.HandoffLifecycleState;
import com.voicepulse.routing.domain.model.OperatorId;
import com.voicepulse.routing.domain.model.SkillGroup;
import com.voicepulse.routing.domain.ports.outbound.TicketPersistencePort;
import com.voicepulse.shared.event.TicketFormFilledEvent;
import com.voicepulse.shared.model.CallId;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Decorator around {@link TicketPersistencePort} that wraps blocking PostgreSQL JDBC operations in
 * Micrometer {@link Observation} spans.
 */
public final class TracingTicketPersistenceDecorator implements TicketPersistencePort {

    private final TicketPersistencePort delegate;
    private final ObservationRegistry observationRegistry;

    public TracingTicketPersistenceDecorator(
            TicketPersistencePort delegate, ObservationRegistry observationRegistry) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        this.observationRegistry =
                Objects.requireNonNull(observationRegistry, "observationRegistry must not be null");
    }

    @Override
    public void saveTicket(
            TicketFormFilledEvent event,
            SkillGroup skillGroup,
            HandoffLifecycleState initialState) {
        Objects.requireNonNull(event, "event must not be null");
        observeVoid(
                "postgres.ticket.save",
                event.callId().toString(),
                () -> delegate.saveTicket(event, skillGroup, initialState));
    }

    @Override
    public void updateTicketStatus(UUID ticketId, String status, Instant updatedAt) {
        Objects.requireNonNull(ticketId, "ticketId must not be null");
        observeVoid(
                "postgres.ticket.update_status",
                ticketId.toString(),
                () -> delegate.updateTicketStatus(ticketId, status, updatedAt));
    }

    @Override
    public void recordHandoffAuditLog(
            CallId callId,
            String eventType,
            String sourceState,
            String targetState,
            OperatorId operatorId,
            Map<String, Object> details,
            Instant occurredAt) {
        Objects.requireNonNull(callId, "callId must not be null");
        observeVoid(
                "postgres.handoff_audit.insert",
                callId.toString(),
                () ->
                        delegate.recordHandoffAuditLog(
                                callId,
                                eventType,
                                sourceState,
                                targetState,
                                operatorId,
                                details,
                                occurredAt));
    }

    @Override
    public Optional<TicketFormFilledEvent> findTicketByCallId(CallId callId) {
        Objects.requireNonNull(callId, "callId must not be null");
        Observation observation =
                Observation.createNotStarted("postgres.ticket.find_by_call_id", observationRegistry)
                        .lowCardinalityKeyValue("db.system", "postgresql")
                        .highCardinalityKeyValue("callId", callId.toString())
                        .start();
        try (Observation.Scope ignored = observation.openScope()) {
            return delegate.findTicketByCallId(callId);
        } catch (RuntimeException | Error ex) {
            observation.error(ex);
            throw ex;
        } finally {
            observation.stop();
        }
    }

    @Override
    public List<CompletedTicketSummary> findRecentCompletedTickets(int limit) {
        Observation observation =
                Observation.createNotStarted(
                                "postgres.ticket.find_recent_completed", observationRegistry)
                        .lowCardinalityKeyValue("db.system", "postgresql")
                        .highCardinalityKeyValue("limit", Integer.toString(limit))
                        .start();
        try (Observation.Scope ignored = observation.openScope()) {
            return delegate.findRecentCompletedTickets(limit);
        } catch (RuntimeException | Error ex) {
            observation.error(ex);
            throw ex;
        } finally {
            observation.stop();
        }
    }

    private void observeVoid(String observationName, String entityId, Runnable action) {
        Observation observation =
                Observation.createNotStarted(observationName, observationRegistry)
                        .lowCardinalityKeyValue("db.system", "postgresql")
                        .highCardinalityKeyValue("entity.id", entityId)
                        .start();
        try (Observation.Scope ignored = observation.openScope()) {
            action.run();
        } catch (RuntimeException | Error ex) {
            observation.error(ex);
            throw ex;
        } finally {
            observation.stop();
        }
    }
}
