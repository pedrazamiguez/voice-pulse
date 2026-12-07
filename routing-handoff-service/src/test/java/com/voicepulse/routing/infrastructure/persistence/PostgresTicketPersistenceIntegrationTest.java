package com.voicepulse.routing.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.instancio.Select.field;

import com.voicepulse.routing.RoutingHandoffApplication;
import com.voicepulse.routing.domain.model.CompletedTicketSummary;
import com.voicepulse.routing.domain.model.HandoffLifecycleState;
import com.voicepulse.routing.domain.model.OperatorId;
import com.voicepulse.routing.domain.model.SkillGroup;
import com.voicepulse.routing.domain.ports.outbound.TicketPersistencePort;
import com.voicepulse.routing.infrastructure.persistence.model.CallSessionEntity;
import com.voicepulse.routing.infrastructure.persistence.model.DisruptionTicketEntity;
import com.voicepulse.routing.infrastructure.persistence.model.OperatorHandoffLogEntity;
import com.voicepulse.routing.infrastructure.persistence.repository.CallSessionRepository;
import com.voicepulse.routing.infrastructure.persistence.repository.DisruptionTicketRepository;
import com.voicepulse.routing.infrastructure.persistence.repository.OperatorHandoffLogRepository;
import com.voicepulse.routing.infrastructure.tracing.TracingTicketPersistenceDecorator;
import com.voicepulse.shared.event.TicketFormFilledEvent;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.DisruptionReason;
import com.voicepulse.shared.model.FlightNumber;
import com.voicepulse.shared.model.Pnr;
import com.voicepulse.shared.model.RebookingPreference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.instancio.Instancio;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * PostgreSQL 16 Testcontainers integration test verifying {@link
 * SpringDataTicketPersistenceAdapter} against {@code config/postgres/init-db.sql} (RFC-0001 §3,
 * Epic #140 Phase 2).
 */
@SpringBootTest(
        classes = RoutingHandoffApplication.class,
        properties = {
            "spring.main.web-application-type=none",
            "voicepulse.routing.persistence.enabled=true",
            "voicepulse.routing.redis.enabled=false",
            "voicepulse.routing.kafka.enabled=false",
            "spring.autoconfigure.exclude="
                + "org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.redis.RedisReactiveAutoConfiguration"
        })
@Testcontainers
@DirtiesContext
@DisplayName("PostgreSQL 16 Ticket & Audit Persistence Integration Tests")
class PostgresTicketPersistenceIntegrationTest {

    private static final Instant CREATED_AT = Instant.parse("2026-11-14T10:15:30Z");

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
                    .withDatabaseName("voicepulse")
                    .withUsername("voicepulse")
                    .withPassword("voicepulse")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath(resolveInitDbSqlPath()),
                            "/docker-entrypoint-initdb.d/init-db.sql");

    private final TicketPersistencePort persistencePort;
    private final JdbcTemplate jdbcTemplate;
    private final CallSessionRepository callSessionRepository;
    private final DisruptionTicketRepository disruptionTicketRepository;
    private final OperatorHandoffLogRepository operatorHandoffLogRepository;

    PostgresTicketPersistenceIntegrationTest(
            @Autowired TicketPersistencePort persistencePort,
            @Autowired JdbcTemplate jdbcTemplate,
            @Autowired CallSessionRepository callSessionRepository,
            @Autowired DisruptionTicketRepository disruptionTicketRepository,
            @Autowired OperatorHandoffLogRepository operatorHandoffLogRepository) {
        this.persistencePort = persistencePort;
        this.jdbcTemplate = jdbcTemplate;
        this.callSessionRepository = callSessionRepository;
        this.disruptionTicketRepository = disruptionTicketRepository;
        this.operatorHandoffLogRepository = operatorHandoffLogRepository;
    }

    @DynamicPropertySource
    static void registerPostgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
    }

    private static Path resolveInitDbSqlPath() {
        Path direct = Path.of("config/postgres/init-db.sql");
        if (Files.exists(direct)) {
            return direct;
        }
        Path parent = Path.of("../config/postgres/init-db.sql");
        if (Files.exists(parent)) {
            return parent;
        }
        throw new IllegalStateException("Could not locate config/postgres/init-db.sql");
    }

    private static TicketFormFilledEvent sampleEvent(
            CallId callId, Map<String, Object> payload, Instant timestamp) {
        return Instancio.of(TicketFormFilledEvent.class)
                .set(field(TicketFormFilledEvent::callId), callId)
                .set(field(TicketFormFilledEvent::passengerName), "Andres Pedraza")
                .set(field(TicketFormFilledEvent::pnr), new Pnr("A8F9X2"))
                .set(field(TicketFormFilledEvent::originalFlightNumber), new FlightNumber("SW-104"))
                .set(
                        field(TicketFormFilledEvent::disruptionReason),
                        DisruptionReason.CANCELED_WEATHER)
                .set(
                        field(TicketFormFilledEvent::rebookingPreference),
                        RebookingPreference.NEXT_AVAILABLE)
                .set(field(TicketFormFilledEvent::hotelRequired), true)
                .set(field(TicketFormFilledEvent::specialAssistance), false)
                .set(field(TicketFormFilledEvent::targetSkillGroup), "DISRUPTION_DESK_GOLD")
                .set(field(TicketFormFilledEvent::payload), payload)
                .set(field(TicketFormFilledEvent::timestamp), timestamp)
                .create();
    }

    @Test
    @DisplayName("Should wire SpringDataTicketPersistenceAdapter over NoOp fallback")
    void shouldWireSpringDataPersistenceAdapter() {
        assertThat(persistencePort)
                .isInstanceOfAny(
                        TracingTicketPersistenceDecorator.class,
                        SpringDataTicketPersistenceAdapter.class);
    }

    @Test
    @DisplayName("Should persist call_sessions, disruption_tickets with JSONB, and round-trip")
    void shouldPersistAndRoundTripTicketWithJsonbPayload() {
        CallId callId = CallId.generate();
        Map<String, Object> payload =
                Map.of(
                        "departure_airport", "CTU",
                        "arrival_airport", "MAD",
                        "party_size", 2,
                        "hotel_rooms", 1,
                        "baggage_claim_tag", "SW-BG-4921");
        TicketFormFilledEvent event = sampleEvent(callId, payload, CREATED_AT);
        HandoffLifecycleState queued =
                new HandoffLifecycleState.Queued(
                        callId, event.ticketId(), SkillGroup.DISRUPTION_DESK_GOLD, 1, CREATED_AT);

        persistencePort.saveTicket(event, SkillGroup.DISRUPTION_DESK_GOLD, queued);

        Optional<TicketFormFilledEvent> found = persistencePort.findTicketByCallId(callId);
        assertThat(found).contains(event);

        String baggageTag =
                jdbcTemplate.queryForObject(
                        "SELECT payload ->> 'baggage_claim_tag' FROM disruption_tickets WHERE"
                                + " ticket_id = ?",
                        String.class,
                        event.ticketId().toString());
        assertThat(baggageTag).isEqualTo("SW-BG-4921");

        Integer ginMatchCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM disruption_tickets WHERE payload @> ?::jsonb AND"
                                + " ticket_id = ?",
                        Integer.class,
                        "{\"hotel_rooms\": 1}",
                        event.ticketId().toString());
        assertThat(ginMatchCount).isEqualTo(1);
    }

    @Test
    @DisplayName("Should perform idempotent upsert on duplicate ticket_id and update status")
    void shouldPerformIdempotentUpsertAndStatusUpdate() {
        CallId callId = CallId.generate();
        TicketFormFilledEvent firstEvent = sampleEvent(callId, Map.of("attempt", 1), CREATED_AT);
        HandoffLifecycleState queued =
                new HandoffLifecycleState.Queued(
                        callId,
                        firstEvent.ticketId(),
                        SkillGroup.DISRUPTION_DESK_GOLD,
                        1,
                        CREATED_AT);

        persistencePort.saveTicket(firstEvent, SkillGroup.DISRUPTION_DESK_GOLD, queued);

        Instant retryAt = CREATED_AT.plusSeconds(10);
        TicketFormFilledEvent duplicateDelivery =
                new TicketFormFilledEvent(
                        callId,
                        firstEvent.ticketId(),
                        "Andres Pedraza Miguez",
                        firstEvent.pnr(),
                        firstEvent.originalFlightNumber(),
                        firstEvent.disruptionReason(),
                        RebookingPreference.REFUND_REQUESTED,
                        false,
                        true,
                        firstEvent.targetSkillGroup(),
                        Map.of("attempt", 2),
                        retryAt);
        HandoffLifecycleState assigned =
                new HandoffLifecycleState.Assigned(
                        callId,
                        firstEvent.ticketId(),
                        OperatorId.fromString("op-senior-1"),
                        SkillGroup.DISRUPTION_DESK_GOLD,
                        retryAt);

        persistencePort.saveTicket(duplicateDelivery, SkillGroup.DISRUPTION_DESK_GOLD, assigned);

        Integer ticketCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM disruption_tickets WHERE ticket_id = ?",
                        Integer.class,
                        firstEvent.ticketId().toString());
        assertThat(ticketCount).isEqualTo(1);

        String storedName =
                jdbcTemplate.queryForObject(
                        "SELECT passenger_name FROM disruption_tickets WHERE ticket_id = ?",
                        String.class,
                        firstEvent.ticketId().toString());
        assertThat(storedName).isEqualTo("Andres Pedraza Miguez");

        Instant completedAt = retryAt.plusSeconds(45);
        persistencePort.updateTicketStatus(firstEvent.ticketId(), "COMPLETED", completedAt);

        String storedStatus =
                jdbcTemplate.queryForObject(
                        "SELECT status FROM disruption_tickets WHERE ticket_id = ?",
                        String.class,
                        firstEvent.ticketId().toString());
        assertThat(storedStatus).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("Should record ordered operator_handoff_logs audit entries with JSONB details")
    void shouldRecordOperatorHandoffAuditLogs() {
        CallId callId = CallId.generate();
        OperatorId operatorId = OperatorId.fromString("op-audit-9");
        Instant t1 = CREATED_AT;
        Instant t2 = CREATED_AT.plusSeconds(15);

        persistencePort.recordHandoffAuditLog(
                callId,
                "TICKET_QUEUED",
                null,
                "QUEUED",
                null,
                Map.of("queuePosition", 1, "skillGroup", "DISRUPTION_DESK_GOLD"),
                t1);
        persistencePort.recordHandoffAuditLog(
                callId,
                "OPERATOR_ASSIGNED",
                "QUEUED",
                "ASSIGNED",
                operatorId,
                Map.of("bridgeEndpoint", "/ws/operators/op-audit-9/calls/" + callId + "/audio"),
                t2);

        List<Map<String, Object>> logs =
                jdbcTemplate.queryForList(
                        "SELECT event_type, source_state, target_state, operator_id,"
                                + " details ->> 'skillGroup' AS skill_group FROM"
                                + " operator_handoff_logs WHERE call_id = ? ORDER BY id ASC",
                        callId.value());

        assertThat(logs).hasSize(2);
        assertThat(logs.get(0))
                .containsEntry("event_type", "TICKET_QUEUED")
                .containsEntry("source_state", null)
                .containsEntry("target_state", "QUEUED")
                .containsEntry("operator_id", null)
                .containsEntry("skill_group", "DISRUPTION_DESK_GOLD");
        assertThat(logs.get(1))
                .containsEntry("event_type", "OPERATOR_ASSIGNED")
                .containsEntry("source_state", "QUEUED")
                .containsEntry("target_state", "ASSIGNED")
                .containsEntry("operator_id", "op-audit-9");

        String sessionOperator =
                jdbcTemplate.queryForObject(
                        "SELECT assigned_operator_id FROM call_sessions WHERE call_id = ?",
                        String.class,
                        callId.value());
        assertThat(sessionOperator).isEqualTo("op-audit-9");

        List<OperatorHandoffLogEntity> repoLogs =
                operatorHandoffLogRepository.findByCallIdOrderByIdAsc(callId.value());
        assertThat(repoLogs).hasSize(2);
        assertThat(repoLogs.get(0).id()).isNotNull();
        assertThat(repoLogs.get(0).details().entries())
                .containsEntry("skillGroup", "DISRUPTION_DESK_GOLD");
        assertThat(repoLogs.get(1).id()).isGreaterThan(repoLogs.get(0).id());
        assertThat(repoLogs.get(1).details().entries())
                .containsEntry(
                        "bridgeEndpoint", "/ws/operators/op-audit-9/calls/" + callId + "/audio");
    }

    @Test
    @DisplayName(
            "Should preserve created_at and call_sessions.metadata across re-delivery and audit"
                    + " logs")
    void shouldPreserveCreatedAtAndMetadataAcrossUpdatesAndAuditLogs() {
        CallId callId = CallId.generate();
        UUID ticketId = UUID.randomUUID();
        Instant t1 = CREATED_AT;
        Instant t2 = CREATED_AT.plusSeconds(30);
        Instant t3 = CREATED_AT.plusSeconds(60);

        TicketFormFilledEvent initial =
                Instancio.of(TicketFormFilledEvent.class)
                        .set(field(TicketFormFilledEvent::callId), callId)
                        .set(field(TicketFormFilledEvent::ticketId), ticketId)
                        .set(field(TicketFormFilledEvent::pnr), new Pnr("B7X4K2"))
                        .set(
                                field(TicketFormFilledEvent::originalFlightNumber),
                                new FlightNumber("SW-210"))
                        .set(
                                field(TicketFormFilledEvent::disruptionReason),
                                DisruptionReason.DELAYED_MAINTENANCE)
                        .set(
                                field(TicketFormFilledEvent::rebookingPreference),
                                RebookingPreference.NEXT_AVAILABLE)
                        .set(field(TicketFormFilledEvent::targetSkillGroup), "DISRUPTION_DESK_GOLD")
                        .set(field(TicketFormFilledEvent::payload), Map.of("seat", "4C"))
                        .set(field(TicketFormFilledEvent::timestamp), t1)
                        .create();

        HandoffLifecycleState queued =
                new HandoffLifecycleState.Queued(
                        callId, ticketId, SkillGroup.DISRUPTION_DESK_GOLD, 10, t1);
        persistencePort.saveTicket(initial, SkillGroup.DISRUPTION_DESK_GOLD, queued);

        TicketFormFilledEvent redelivered =
                new TicketFormFilledEvent(
                        callId,
                        ticketId,
                        initial.passengerName(),
                        initial.pnr(),
                        initial.originalFlightNumber(),
                        initial.disruptionReason(),
                        initial.rebookingPreference(),
                        true,
                        false,
                        initial.targetSkillGroup(),
                        Map.of("seat", "4C", "hotelVoucher", true),
                        t2);
        OperatorId operatorId = OperatorId.fromString("op-preserver-1");
        HandoffLifecycleState assigned =
                new HandoffLifecycleState.Assigned(
                        callId, ticketId, operatorId, SkillGroup.DISRUPTION_DESK_GOLD, t2);
        persistencePort.saveTicket(redelivered, SkillGroup.DISRUPTION_DESK_GOLD, assigned);

        persistencePort.recordHandoffAuditLog(
                callId,
                "OPERATOR_ASSIGNED",
                "QUEUED",
                "ASSIGNED",
                operatorId,
                Map.of("bridgeEndpoint", "/ws/bridge/preserver"),
                t3);

        Optional<DisruptionTicketEntity> ticketEntityOpt =
                disruptionTicketRepository.findFirstByCallIdOrderByCreatedAtDesc(callId.value());
        assertThat(ticketEntityOpt).isPresent();
        assertThat(ticketEntityOpt.get().createdAt()).isEqualTo(t1);
        assertThat(ticketEntityOpt.get().updatedAt()).isEqualTo(t2);
        assertThat(ticketEntityOpt.get().payload().entries())
                .containsEntry("seat", "4C")
                .containsEntry("hotelVoucher", true);

        Optional<CallSessionEntity> sessionEntityOpt =
                callSessionRepository.findById(callId.value());
        assertThat(sessionEntityOpt).isPresent();
        assertThat(sessionEntityOpt.get().createdAt()).isEqualTo(t1);
        assertThat(sessionEntityOpt.get().updatedAt()).isEqualTo(t3);
        assertThat(sessionEntityOpt.get().assignedOperatorId()).isEqualTo("op-preserver-1");
        assertThat(sessionEntityOpt.get().metadata().entries())
                .containsEntry("targetSkillGroup", "DISRUPTION_DESK_GOLD");

        Optional<TicketFormFilledEvent> found = persistencePort.findTicketByCallId(callId);
        assertThat(found).isPresent();
        assertThat(found.get().targetSkillGroup()).isEqualTo("DISRUPTION_DESK_GOLD");
        assertThat(found.get().timestamp()).isEqualTo(t1);
    }

    @Test
    @DisplayName("Should ignore updateTicketStatus when ticketId does not exist")
    void shouldNoOpUpdateTicketStatusWhenMissing() {
        UUID missingTicketId = UUID.randomUUID();

        persistencePort.updateTicketStatus(missingTicketId, "COMPLETED", CREATED_AT);

        assertThat(disruptionTicketRepository.findById(missingTicketId.toString())).isEmpty();
    }

    @Test
    @DisplayName(
            "Should list recent COMPLETED tickets ordered most-recent-first with operator notes")
    void shouldFindRecentCompletedTicketsOrderedMostRecentFirst() {
        Instant base = Instant.parse("2026-12-07T10:00:00Z");

        // Queued ticket (must be excluded)
        CallId queuedCallId = CallId.generate();
        TicketFormFilledEvent queuedEvent = sampleEvent(queuedCallId, Map.of(), base);
        persistencePort.saveTicket(
                queuedEvent,
                SkillGroup.DISRUPTION_DESK_STANDARD,
                new HandoffLifecycleState.Queued(
                        queuedCallId,
                        queuedEvent.ticketId(),
                        SkillGroup.DISRUPTION_DESK_STANDARD,
                        1,
                        base));

        // Older completed ticket
        CallId olderCallId = CallId.generate();
        TicketFormFilledEvent olderEvent = sampleEvent(olderCallId, Map.of(), base.plusSeconds(10));
        persistencePort.saveTicket(
                olderEvent,
                SkillGroup.DISRUPTION_DESK_GOLD,
                new HandoffLifecycleState.Queued(
                        olderCallId,
                        olderEvent.ticketId(),
                        SkillGroup.DISRUPTION_DESK_GOLD,
                        1,
                        base.plusSeconds(10)));
        Instant olderCompletedAt = base.plusSeconds(60);
        persistencePort.updateTicketStatus(olderEvent.ticketId(), "COMPLETED", olderCompletedAt);
        persistencePort.recordHandoffAuditLog(
                olderCallId,
                "HANDOFF_COMPLETED",
                "ASSIGNED",
                "COMPLETED",
                OperatorId.fromString("op-older"),
                Map.of("resolutionNotes", "Older resolution"),
                olderCompletedAt);

        // Newer completed ticket
        CallId newerCallId = CallId.generate();
        TicketFormFilledEvent newerEvent = sampleEvent(newerCallId, Map.of(), base.plusSeconds(20));
        persistencePort.saveTicket(
                newerEvent,
                SkillGroup.DISRUPTION_DESK_GOLD,
                new HandoffLifecycleState.Queued(
                        newerCallId,
                        newerEvent.ticketId(),
                        SkillGroup.DISRUPTION_DESK_GOLD,
                        1,
                        base.plusSeconds(20)));
        Instant newerCompletedAt = base.plusSeconds(120);
        persistencePort.updateTicketStatus(newerEvent.ticketId(), "COMPLETED", newerCompletedAt);
        persistencePort.recordHandoffAuditLog(
                newerCallId,
                "HANDOFF_COMPLETED",
                "ASSIGNED",
                "COMPLETED",
                OperatorId.fromString("op-newer"),
                Map.of("resolutionNotes", "Newer resolution"),
                newerCompletedAt);

        List<CompletedTicketSummary> recent = persistencePort.findRecentCompletedTickets(10);

        assertThat(recent)
                .extracting(CompletedTicketSummary::callId)
                .containsSubsequence(newerCallId, olderCallId)
                .doesNotContain(queuedCallId);

        CompletedTicketSummary newerSummary =
                recent.stream()
                        .filter(item -> newerCallId.equals(item.callId()))
                        .findFirst()
                        .orElseThrow();
        assertThat(newerSummary.completedByOperatorId())
                .isEqualTo(OperatorId.fromString("op-newer"));
        assertThat(newerSummary.resolutionNotes()).isEqualTo("Newer resolution");
        assertThat(newerSummary.skillGroup()).isEqualTo("DISRUPTION_DESK_GOLD");
        assertThat(newerSummary.completedAt()).isEqualTo(newerCompletedAt);
    }
}
