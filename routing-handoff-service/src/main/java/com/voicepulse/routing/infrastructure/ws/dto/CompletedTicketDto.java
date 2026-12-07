package com.voicepulse.routing.infrastructure.ws.dto;

import java.time.Instant;

/** Immutable REST response DTO summarizing a completed airline disruption ticket. */
public record CompletedTicketDto(
        String ticketId,
        String callId,
        String pnr,
        String passengerName,
        String originalFlightNumber,
        String disruptionReason,
        String rebookingPreference,
        boolean hotelRequired,
        boolean specialAssistance,
        String priority,
        String summary,
        String skillGroup,
        String completedByOperatorId,
        String resolutionNotes,
        Instant createdAt,
        Instant completedAt) {}
