package com.voicepulse.routing.domain.model;

import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.DisruptionReason;
import com.voicepulse.shared.model.FlightNumber;
import com.voicepulse.shared.model.Pnr;
import com.voicepulse.shared.model.RebookingPreference;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure domain summary of a completed disruption ticket enriched with operator attribution,
 * resolution notes, and completion timestamp.
 */
public record CompletedTicketSummary(
        UUID ticketId,
        CallId callId,
        Pnr pnr,
        String passengerName,
        FlightNumber originalFlightNumber,
        DisruptionReason disruptionReason,
        RebookingPreference rebookingPreference,
        boolean hotelRequired,
        boolean specialAssistance,
        String priority,
        String summary,
        String skillGroup,
        OperatorId completedByOperatorId,
        String resolutionNotes,
        Instant createdAt,
        Instant completedAt) {

    public CompletedTicketSummary {
        Objects.requireNonNull(ticketId, "ticketId cannot be null");
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(pnr, "pnr cannot be null");
        Objects.requireNonNull(passengerName, "passengerName cannot be null");
        Objects.requireNonNull(originalFlightNumber, "originalFlightNumber cannot be null");
        Objects.requireNonNull(disruptionReason, "disruptionReason cannot be null");
        Objects.requireNonNull(rebookingPreference, "rebookingPreference cannot be null");
        Objects.requireNonNull(priority, "priority cannot be null");
        Objects.requireNonNull(skillGroup, "skillGroup cannot be null");
        Objects.requireNonNull(createdAt, "createdAt cannot be null");
        Objects.requireNonNull(completedAt, "completedAt cannot be null");

        if (passengerName.isBlank()) {
            throw new IllegalArgumentException("passengerName cannot be blank");
        }
        if (priority.isBlank()) {
            throw new IllegalArgumentException("priority cannot be blank");
        }
        if (skillGroup.isBlank()) {
            throw new IllegalArgumentException("skillGroup cannot be blank");
        }

        passengerName = passengerName.trim();
        priority = priority.trim();
        skillGroup = skillGroup.trim();
        summary = summary == null ? "" : summary.trim();
        resolutionNotes = resolutionNotes == null ? "" : resolutionNotes.trim();
    }
}
