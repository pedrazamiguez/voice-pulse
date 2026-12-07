package com.voicepulse.routing.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.instancio.Select.field;

import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.DisruptionReason;
import com.voicepulse.shared.model.FlightNumber;
import com.voicepulse.shared.model.Pnr;
import com.voicepulse.shared.model.RebookingPreference;
import java.time.Instant;
import java.util.UUID;
import org.instancio.Instancio;
import org.instancio.Model;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("CompletedTicketSummary Pure Domain Tests")
class CompletedTicketSummaryDomainTest {

    private static final Instant CREATED_AT = Instant.parse("2026-12-07T11:50:00Z");
    private static final Instant COMPLETED_AT = Instant.parse("2026-12-07T12:04:15Z");

    private static final Model<CompletedTicketSummary> BASE_MODEL =
            Instancio.of(CompletedTicketSummary.class)
                    .set(field(CompletedTicketSummary::pnr), new Pnr("A8F9X2"))
                    .set(
                            field(CompletedTicketSummary::originalFlightNumber),
                            new FlightNumber("SW-104"))
                    .set(field(CompletedTicketSummary::passengerName), "  Jane Doe  ")
                    .set(field(CompletedTicketSummary::priority), " HIGH ")
                    .set(field(CompletedTicketSummary::skillGroup), " DISRUPTION_DESK_GOLD ")
                    .set(field(CompletedTicketSummary::summary), "  Flight canceled  ")
                    .set(
                            field(CompletedTicketSummary::completedByOperatorId),
                            OperatorId.fromString("op-alex-1"))
                    .set(field(CompletedTicketSummary::resolutionNotes), "  Rebooked on SW-210  ")
                    .set(field(CompletedTicketSummary::createdAt), CREATED_AT)
                    .set(field(CompletedTicketSummary::completedAt), COMPLETED_AT)
                    .toModel();

    @Test
    @DisplayName("Should construct valid CompletedTicketSummary and normalize text fields")
    void shouldConstructAndNormalizeSummary() {
        CompletedTicketSummary summary = Instancio.create(BASE_MODEL);

        assertThat(summary.passengerName()).isEqualTo("Jane Doe");
        assertThat(summary.priority()).isEqualTo("HIGH");
        assertThat(summary.skillGroup()).isEqualTo("DISRUPTION_DESK_GOLD");
        assertThat(summary.summary()).isEqualTo("Flight canceled");
        assertThat(summary.resolutionNotes()).isEqualTo("Rebooked on SW-210");
        assertThat(summary.completedByOperatorId()).isEqualTo(OperatorId.fromString("op-alex-1"));
        assertThat(summary.createdAt()).isEqualTo(CREATED_AT);
        assertThat(summary.completedAt()).isEqualTo(COMPLETED_AT);
    }

    @Test
    @DisplayName("Should allow optional completedByOperatorId and normalize null notes/summary")
    void shouldAllowOptionalOperatorAndNormalizeNullOptionalStrings() {
        CompletedTicketSummary summary =
                new CompletedTicketSummary(
                        UUID.randomUUID(),
                        CallId.generate(),
                        new Pnr("A8F9X2"),
                        "Jane Doe",
                        new FlightNumber("SW-104"),
                        DisruptionReason.CANCELED_WEATHER,
                        RebookingPreference.NEXT_AVAILABLE,
                        true,
                        false,
                        "HIGH",
                        null,
                        "DISRUPTION_DESK_STANDARD",
                        null,
                        null,
                        CREATED_AT,
                        COMPLETED_AT);

        assertThat(summary.completedByOperatorId()).isNull();
        assertThat(summary.summary()).isEmpty();
        assertThat(summary.resolutionNotes()).isEmpty();
    }

    @Test
    @DisplayName("Should reject null and blank required fields")
    void shouldRejectNullAndBlankRequiredFields() {
        CompletedTicketSummary valid = Instancio.create(BASE_MODEL);

        assertThatThrownBy(
                        () ->
                                new CompletedTicketSummary(
                                        null,
                                        valid.callId(),
                                        valid.pnr(),
                                        valid.passengerName(),
                                        valid.originalFlightNumber(),
                                        valid.disruptionReason(),
                                        valid.rebookingPreference(),
                                        true,
                                        false,
                                        valid.priority(),
                                        valid.summary(),
                                        valid.skillGroup(),
                                        valid.completedByOperatorId(),
                                        valid.resolutionNotes(),
                                        CREATED_AT,
                                        COMPLETED_AT))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("ticketId");

        assertThatThrownBy(
                        () ->
                                new CompletedTicketSummary(
                                        valid.ticketId(),
                                        valid.callId(),
                                        valid.pnr(),
                                        "   ",
                                        valid.originalFlightNumber(),
                                        valid.disruptionReason(),
                                        valid.rebookingPreference(),
                                        true,
                                        false,
                                        valid.priority(),
                                        valid.summary(),
                                        valid.skillGroup(),
                                        valid.completedByOperatorId(),
                                        valid.resolutionNotes(),
                                        CREATED_AT,
                                        COMPLETED_AT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("passengerName");

        assertThatThrownBy(
                        () ->
                                new CompletedTicketSummary(
                                        valid.ticketId(),
                                        valid.callId(),
                                        valid.pnr(),
                                        valid.passengerName(),
                                        valid.originalFlightNumber(),
                                        valid.disruptionReason(),
                                        valid.rebookingPreference(),
                                        true,
                                        false,
                                        "  ",
                                        valid.summary(),
                                        valid.skillGroup(),
                                        valid.completedByOperatorId(),
                                        valid.resolutionNotes(),
                                        CREATED_AT,
                                        COMPLETED_AT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("priority");

        assertThatThrownBy(
                        () ->
                                new CompletedTicketSummary(
                                        valid.ticketId(),
                                        valid.callId(),
                                        valid.pnr(),
                                        valid.passengerName(),
                                        valid.originalFlightNumber(),
                                        valid.disruptionReason(),
                                        valid.rebookingPreference(),
                                        true,
                                        false,
                                        valid.priority(),
                                        valid.summary(),
                                        "  ",
                                        valid.completedByOperatorId(),
                                        valid.resolutionNotes(),
                                        CREATED_AT,
                                        COMPLETED_AT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("skillGroup");

        assertThatThrownBy(
                        () ->
                                new CompletedTicketSummary(
                                        valid.ticketId(),
                                        valid.callId(),
                                        valid.pnr(),
                                        valid.passengerName(),
                                        valid.originalFlightNumber(),
                                        valid.disruptionReason(),
                                        valid.rebookingPreference(),
                                        true,
                                        false,
                                        valid.priority(),
                                        valid.summary(),
                                        valid.skillGroup(),
                                        valid.completedByOperatorId(),
                                        valid.resolutionNotes(),
                                        CREATED_AT,
                                        null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("completedAt");
    }
}
