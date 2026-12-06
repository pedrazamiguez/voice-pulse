package com.voicepulse.conversation.domain.statemachine;

import com.voicepulse.conversation.domain.model.ConversationTurn;
import com.voicepulse.conversation.domain.model.TranscriptSpeaker;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure domain bounded accumulator maintaining ordered {@link ConversationTurn} entries and
 * projecting them into the payload schema expected by downstream handoff consumers.
 */
public final class ConversationTranscript {

    public static final int DEFAULT_MAX_TURNS = 200;

    private final int maxTurns;
    private final Deque<ConversationTurn> turns;

    /**
     * Creates a transcript accumulator with the default bounded capacity ({@value
     * #DEFAULT_MAX_TURNS}).
     */
    public ConversationTranscript() {
        this(DEFAULT_MAX_TURNS);
    }

    /**
     * Creates a transcript accumulator with an explicit bounded capacity.
     *
     * @param maxTurns maximum retained turns before oldest entries are evicted (> 0)
     */
    public ConversationTranscript(int maxTurns) {
        if (maxTurns <= 0) {
            throw new IllegalArgumentException("maxTurns must be positive: " + maxTurns);
        }
        this.maxTurns = maxTurns;
        this.turns = new ArrayDeque<>(Math.min(maxTurns, 32));
    }

    /**
     * Appends an immutable conversational turn, evicting the oldest entry when capacity is reached.
     *
     * @param speaker turn speaker ({@link TranscriptSpeaker#CALLER} or {@link
     *     TranscriptSpeaker#BOT})
     * @param text spoken or synthesized utterance text (non-blank)
     * @param timestamp UTC timestamp of the utterance
     * @return recorded immutable {@link ConversationTurn}
     */
    public ConversationTurn append(TranscriptSpeaker speaker, String text, Instant timestamp) {
        ConversationTurn turn = new ConversationTurn(speaker, text, timestamp);
        if (turns.size() >= maxTurns) {
            turns.removeFirst();
        }
        turns.addLast(turn);
        return turn;
    }

    /** Returns an immutable chronological snapshot of recorded turns. */
    public List<ConversationTurn> snapshot() {
        return List.copyOf(turns);
    }

    /**
     * Projects recorded turns into immutable payload maps matching {@code
     * TranscriptContextExtractor}.
     */
    public List<Map<String, Object>> toPayloadEntries() {
        return toPayloadEntries(snapshot());
    }

    /** Projects an explicit list of {@link ConversationTurn} entries into payload maps. */
    public static List<Map<String, Object>> toPayloadEntries(List<ConversationTurn> turns) {
        Objects.requireNonNull(turns, "turns cannot be null");
        if (turns.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> entries = new ArrayList<>(turns.size());
        for (ConversationTurn turn : turns) {
            entries.add(
                    Map.of(
                            "speaker", turn.speaker().name(),
                            "text", turn.text(),
                            "timestamp", turn.timestamp().toString()));
        }
        return List.copyOf(entries);
    }

    /** Returns the current number of retained turns. */
    public int size() {
        return turns.size();
    }

    /** Returns true if no turns have been recorded. */
    public boolean isEmpty() {
        return turns.isEmpty();
    }
}
