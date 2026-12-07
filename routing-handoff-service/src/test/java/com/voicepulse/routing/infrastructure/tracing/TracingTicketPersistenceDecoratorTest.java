package com.voicepulse.routing.infrastructure.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voicepulse.routing.domain.model.CompletedTicketSummary;
import com.voicepulse.routing.domain.model.HandoffLifecycleState;
import com.voicepulse.routing.domain.model.OperatorId;
import com.voicepulse.routing.domain.model.SkillGroup;
import com.voicepulse.routing.domain.ports.outbound.TicketPersistencePort;
import com.voicepulse.shared.event.TicketFormFilledEvent;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.DisruptionReason;
import com.voicepulse.shared.model.FlightNumber;
import com.voicepulse.shared.model.Pnr;
import com.voicepulse.shared.model.RebookingPreference;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TracingTicketPersistenceDecoratorTest {

    @Mock private TicketPersistencePort delegate;

    @Test
    void shouldDelegateAndRecordObservationOnSaveAndFind() {
        List<String> startedObservations = new ArrayList<>();
        ObservationRegistry registry = ObservationRegistry.create();
        registry.observationConfig()
                .observationHandler(
                        new ObservationHandler<Observation.Context>() {
                            @Override
                            public boolean supportsContext(Observation.Context context) {
                                return true;
                            }

                            @Override
                            public void onStart(Observation.Context context) {
                                startedObservations.add(context.getName());
                            }
                        });

        TracingTicketPersistenceDecorator decorator =
                new TracingTicketPersistenceDecorator(delegate, registry);

        CallId callId = CallId.generate();
        UUID ticketId = UUID.randomUUID();
        TicketFormFilledEvent event =
                new TicketFormFilledEvent(
                        callId,
                        ticketId,
                        "Andres Pedraza",
                        new Pnr("A8F9X2"),
                        new FlightNumber("SW-104"),
                        DisruptionReason.CANCELED_WEATHER,
                        RebookingPreference.NEXT_AVAILABLE,
                        true,
                        false,
                        "GOLD",
                        Map.of(),
                        Instant.now());

        HandoffLifecycleState queued =
                new HandoffLifecycleState.Queued(
                        callId, ticketId, SkillGroup.DISRUPTION_DESK_GOLD, 0, Instant.now());

        when(delegate.findTicketByCallId(callId)).thenReturn(Optional.of(event));
        CompletedTicketSummary completedSummary =
                new CompletedTicketSummary(
                        ticketId,
                        callId,
                        new Pnr("A8F9X2"),
                        "Andres Pedraza",
                        new FlightNumber("SW-104"),
                        DisruptionReason.CANCELED_WEATHER,
                        RebookingPreference.NEXT_AVAILABLE,
                        true,
                        false,
                        "HIGH",
                        "Flight canceled",
                        "DISRUPTION_DESK_GOLD",
                        OperatorId.fromString("op-alex-1"),
                        "Rebooked",
                        Instant.now().minusSeconds(60),
                        Instant.now());
        when(delegate.findRecentCompletedTickets(20)).thenReturn(List.of(completedSummary));

        decorator.saveTicket(event, SkillGroup.DISRUPTION_DESK_GOLD, queued);
        Optional<TicketFormFilledEvent> found = decorator.findTicketByCallId(callId);
        List<CompletedTicketSummary> recent = decorator.findRecentCompletedTickets(20);

        verify(delegate).saveTicket(event, SkillGroup.DISRUPTION_DESK_GOLD, queued);
        verify(delegate).findTicketByCallId(callId);
        verify(delegate).findRecentCompletedTickets(20);
        assertThat(found).contains(event);
        assertThat(recent).containsExactly(completedSummary);
        assertThat(startedObservations)
                .containsExactly(
                        "postgres.ticket.save",
                        "postgres.ticket.find_by_call_id",
                        "postgres.ticket.find_recent_completed");
    }

    @Test
    void shouldWorkWithObservationRegistryNoOp() {
        TracingTicketPersistenceDecorator decorator =
                new TracingTicketPersistenceDecorator(delegate, ObservationRegistry.NOOP);
        UUID ticketId = UUID.randomUUID();
        Instant now = Instant.now();

        decorator.updateTicketStatus(ticketId, "ASSIGNED", now);

        verify(delegate).updateTicketStatus(ticketId, "ASSIGNED", now);
    }
}
