package com.voicepulse.conversation.domain.event;

import com.voicepulse.conversation.domain.model.ConversationTurn;
import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import java.util.Objects;

/** Domain event emitted when a caller or bot utterance is appended to the session transcript. */
public record TranscriptTurnRecorded(CallId callId, ConversationTurn turn, Instant occurredAt)
        implements ConversationDomainEvent {

    public TranscriptTurnRecorded {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(turn, "turn cannot be null");
        Objects.requireNonNull(occurredAt, "occurredAt cannot be null");
    }
}
