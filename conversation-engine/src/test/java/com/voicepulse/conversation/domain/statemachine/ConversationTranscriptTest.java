package com.voicepulse.conversation.domain.statemachine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.conversation.domain.model.ConversationTurn;
import com.voicepulse.conversation.domain.model.TranscriptSpeaker;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ConversationTranscript Pure Domain Tests")
class ConversationTranscriptTest {

    private static final Instant T0 = Instant.parse("2026-12-06T16:57:00Z");

    @Test
    @DisplayName("appends turns in chronological order and returns immutable snapshots")
    void appendsOrderedTurnsAndReturnsImmutableSnapshots() {
        ConversationTranscript transcript = new ConversationTranscript();
        assertThat(transcript.isEmpty()).isTrue();

        ConversationTurn botTurn =
                transcript.append(TranscriptSpeaker.BOT, "  Welcome to SkyWay!  ", T0);
        ConversationTurn callerTurn =
                transcript.append(
                        TranscriptSpeaker.CALLER, "Alpha 8 Foxtrot 9 Xray 2", T0.plusSeconds(3));

        assertThat(botTurn.text()).isEqualTo("Welcome to SkyWay!");
        assertThat(transcript.size()).isEqualTo(2);
        assertThat(transcript.isEmpty()).isFalse();

        List<ConversationTurn> snapshot = transcript.snapshot();
        assertThat(snapshot).containsExactly(botTurn, callerTurn);
        assertThatThrownBy(() -> snapshot.add(botTurn))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("evicts oldest turns when bounded capacity is reached")
    void evictsOldestTurnsAtCapacity() {
        ConversationTranscript transcript = new ConversationTranscript(2);

        transcript.append(TranscriptSpeaker.BOT, "First", T0);
        transcript.append(TranscriptSpeaker.CALLER, "Second", T0.plusSeconds(1));
        transcript.append(TranscriptSpeaker.BOT, "Third", T0.plusSeconds(2));

        assertThat(transcript.size()).isEqualTo(2);
        assertThat(transcript.snapshot())
                .extracting(ConversationTurn::text)
                .containsExactly("Second", "Third");
    }

    @Test
    @DisplayName("rejects invalid capacity, null arguments, and blank utterance text")
    void rejectsInvalidInputs() {
        assertThatThrownBy(() -> new ConversationTranscript(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxTurns must be positive");

        ConversationTranscript transcript = new ConversationTranscript();
        assertThatThrownBy(() -> transcript.append(null, "Hello", T0))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> transcript.append(TranscriptSpeaker.CALLER, null, T0))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> transcript.append(TranscriptSpeaker.CALLER, "   ", T0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("text cannot be blank");
        assertThatThrownBy(() -> transcript.append(TranscriptSpeaker.CALLER, "Hello", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("projects recorded turns into TranscriptContextExtractor-compatible payload maps")
    void toPayloadEntriesProducesExpectedSchema() {
        ConversationTranscript transcript = new ConversationTranscript();
        transcript.append(TranscriptSpeaker.BOT, "Please state your PNR.", T0);
        transcript.append(TranscriptSpeaker.CALLER, "A8F9X2", T0.plusSeconds(2));

        List<Map<String, Object>> entries = transcript.toPayloadEntries();
        assertThat(entries)
                .containsExactly(
                        Map.of(
                                "speaker", "BOT",
                                "text", "Please state your PNR.",
                                "timestamp", T0.toString()),
                        Map.of(
                                "speaker", "CALLER",
                                "text", "A8F9X2",
                                "timestamp", T0.plusSeconds(2).toString()));
    }
}
