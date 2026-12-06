package com.voicepulse.conversation.domain.model;

import com.voicepulse.conversation.domain.statemachine.ConversationTranscript;
import com.voicepulse.shared.model.DisruptionReason;
import com.voicepulse.shared.model.RebookingPreference;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Pure domain builder assembling structured escalation payload maps ({@code "transcript"}, {@code
 * "summary"}, {@code "priority"}, {@code "category"}) matching the contract expected by {@code
 * TranscriptContextExtractor}.
 */
public final class TicketPayloadBuilder {

    private TicketPayloadBuilder() {
        // Pure domain utility
    }

    /**
     * Builds an immutable payload map enriched with chronological transcript turns, summary,
     * priority, and category.
     *
     * @param passengerName passenger full name
     * @param flightNumber disrupted flight number
     * @param disruptionReason disruption root cause
     * @param preference rebooking or refund preference
     * @param hotelRequired true if hotel accommodation is required
     * @param specialAssistance true if special assistance is required
     * @param loyaltyTier passenger frequent flyer tier
     * @param targetSkillGroup resolved operator queue skill group
     * @param transcriptTurns ordered conversational transcript turns
     * @return immutable payload map
     */
    public static Map<String, Object> build(
            String passengerName,
            String flightNumber,
            DisruptionReason disruptionReason,
            RebookingPreference preference,
            boolean hotelRequired,
            boolean specialAssistance,
            FrequentFlyerTier loyaltyTier,
            String targetSkillGroup,
            List<ConversationTurn> transcriptTurns) {
        Objects.requireNonNull(passengerName, "passengerName cannot be null");
        Objects.requireNonNull(flightNumber, "flightNumber cannot be null");
        Objects.requireNonNull(disruptionReason, "disruptionReason cannot be null");
        Objects.requireNonNull(preference, "preference cannot be null");
        Objects.requireNonNull(loyaltyTier, "loyaltyTier cannot be null");
        Objects.requireNonNull(targetSkillGroup, "targetSkillGroup cannot be null");
        Objects.requireNonNull(transcriptTurns, "transcriptTurns cannot be null");

        String category = TicketCategory.resolve(hotelRequired, preference).name();
        String priority =
                resolvePriority(hotelRequired, specialAssistance, loyaltyTier, targetSkillGroup)
                        .name();
        String summary =
                String.format(
                        Locale.ROOT,
                        "Flight %s disrupted (%s). Passenger %s requests %s (hotel=%s,"
                                + " assistance=%s).",
                        flightNumber,
                        disruptionReason.name(),
                        passengerName,
                        preference.name(),
                        hotelRequired,
                        specialAssistance);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("category", category);
        payload.put("priority", priority);
        payload.put("summary", summary);
        payload.put("disruptionReason", disruptionReason.name());
        payload.put("rebookingPreference", preference.name());
        payload.put("transcript", ConversationTranscript.toPayloadEntries(transcriptTurns));
        return Map.copyOf(payload);
    }

    private static TicketPriority resolvePriority(
            boolean hotelRequired,
            boolean specialAssistance,
            FrequentFlyerTier loyaltyTier,
            String targetSkillGroup) {
        if (TicketPriority.resolve(hotelRequired, specialAssistance) == TicketPriority.HIGH) {
            return TicketPriority.HIGH;
        }
        if (loyaltyTier == FrequentFlyerTier.GOLD || loyaltyTier == FrequentFlyerTier.PLATINUM) {
            return TicketPriority.HIGH;
        }
        String upperSkill = targetSkillGroup.toUpperCase(Locale.ROOT);
        if (upperSkill.contains("GOLD")
                || upperSkill.contains("PRIORITY")
                || upperSkill.contains("ACCESSIBILITY")) {
            return TicketPriority.HIGH;
        }
        return TicketPriority.NORMAL;
    }
}
