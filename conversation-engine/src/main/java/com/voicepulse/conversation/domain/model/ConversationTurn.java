package com.voicepulse.conversation.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable pure domain value object representing a single spoken or synthesized conversational
 * turn in chronological order.
 */
public record ConversationTurn(TranscriptSpeaker speaker, String text, Instant timestamp) {

    public ConversationTurn {
        Objects.requireNonNull(speaker, "speaker cannot be null");
        Objects.requireNonNull(text, "text cannot be null");
        Objects.requireNonNull(timestamp, "timestamp cannot be null");
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("text cannot be blank");
        }
        text = trimmed;
    }
}
