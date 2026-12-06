package com.voicepulse.conversation.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.shared.model.DisruptionReason;
import com.voicepulse.shared.model.RebookingPreference;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("TicketPayloadBuilder Pure Domain Tests")
class TicketPayloadBuilderTest {

    private static final Instant T0 = Instant.parse("2026-12-06T16:57:00Z");

    @Test
    @DisplayName("builds enriched payload with transcript, summary, HIGH priority, and category")
    @SuppressWarnings("unchecked")
    void build_highPriorityWithHotelAndTranscript_populatesAllFields() {
        List<ConversationTurn> turns =
                List.of(
                        new ConversationTurn(TranscriptSpeaker.BOT, "How can I assist?", T0),
                        new ConversationTurn(
                                TranscriptSpeaker.CALLER,
                                "I need a hotel tonight.",
                                T0.plusSeconds(3)));

        Map<String, Object> payload =
                TicketPayloadBuilder.build(
                        "Andres",
                        "SW-104",
                        DisruptionReason.CANCELED_WEATHER,
                        RebookingPreference.NEXT_AVAILABLE,
                        true,
                        false,
                        FrequentFlyerTier.STANDARD,
                        "DISRUPTION_DESK_STANDARD",
                        turns);

        assertThat(payload)
                .containsEntry("category", "HOTEL_ACCOMMODATION")
                .containsEntry("priority", "HIGH")
                .containsEntry("disruptionReason", "CANCELED_WEATHER")
                .containsEntry("rebookingPreference", "NEXT_AVAILABLE")
                .containsEntry(
                        "summary",
                        "Flight SW-104 disrupted (CANCELED_WEATHER). Passenger Andres requests"
                                + " NEXT_AVAILABLE (hotel=true, assistance=false).");

        List<Map<String, Object>> transcriptEntries =
                (List<Map<String, Object>>) payload.get("transcript");
        assertThat(transcriptEntries)
                .containsExactly(
                        Map.of(
                                "speaker", "BOT",
                                "text", "How can I assist?",
                                "timestamp", T0.toString()),
                        Map.of(
                                "speaker", "CALLER",
                                "text", "I need a hotel tonight.",
                                "timestamp", T0.plusSeconds(3).toString()));
    }

    @Test
    @DisplayName("resolves NORMAL priority for standard non-hotel non-assistance refund request")
    void build_standardRefundWithoutHotelOrAssistance_resolvesNormalPriority() {
        Map<String, Object> payload =
                TicketPayloadBuilder.build(
                        "Jane Doe",
                        "SW-202",
                        DisruptionReason.DELAYED_MAINTENANCE,
                        RebookingPreference.REFUND_REQUESTED,
                        false,
                        false,
                        FrequentFlyerTier.STANDARD,
                        "DISRUPTION_DESK_STANDARD",
                        List.of());

        assertThat(payload)
                .containsEntry("category", "REFUND_DISRUPTION")
                .containsEntry("priority", "NORMAL");
        assertThat((List<?>) payload.get("transcript")).isEmpty();
    }

    @Test
    @DisplayName("elevates priority to HIGH for Gold/Platinum loyalty tier or priority skill group")
    void build_goldLoyaltyOrPrioritySkill_resolvesHighPriority() {
        Map<String, Object> goldPayload =
                TicketPayloadBuilder.build(
                        "Jane Doe",
                        "SW-202",
                        DisruptionReason.CANCELED_WEATHER,
                        RebookingPreference.NEXT_AVAILABLE,
                        false,
                        false,
                        FrequentFlyerTier.GOLD,
                        "DISRUPTION_DESK_STANDARD",
                        List.of());
        assertThat(goldPayload).containsEntry("priority", "HIGH");

        Map<String, Object> skillPayload =
                TicketPayloadBuilder.build(
                        "Jane Doe",
                        "SW-202",
                        DisruptionReason.CANCELED_WEATHER,
                        RebookingPreference.NEXT_AVAILABLE,
                        false,
                        false,
                        FrequentFlyerTier.STANDARD,
                        "DISRUPTION_DESK_PRIORITY",
                        List.of());
        assertThat(skillPayload).containsEntry("priority", "HIGH");
    }

    @Test
    @DisplayName("rejects null arguments")
    void build_rejectsNullArguments() {
        assertThatThrownBy(
                        () ->
                                TicketPayloadBuilder.build(
                                        null,
                                        "SW-104",
                                        DisruptionReason.CANCELED_WEATHER,
                                        RebookingPreference.NEXT_AVAILABLE,
                                        false,
                                        false,
                                        FrequentFlyerTier.STANDARD,
                                        "DISRUPTION_DESK_STANDARD",
                                        List.of()))
                .isInstanceOf(NullPointerException.class);
    }
}
