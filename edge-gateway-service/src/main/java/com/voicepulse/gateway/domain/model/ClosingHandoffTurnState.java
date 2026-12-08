package com.voicepulse.gateway.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Pure domain state machine tracking delivery of the closing {@code HandoffReady} bot TTS turn so
 * an early {@code OperatorRerouteSignal} does not drop or flush the closing announcement.
 */
public sealed interface ClosingHandoffTurnState
        permits ClosingHandoffTurnState.None,
                ClosingHandoffTurnState.AwaitingClosingAudio,
                ClosingHandoffTurnState.StreamingClosingAudio,
                ClosingHandoffTurnState.Completed {

    /** No closing handoff announcement is currently pending or active. */
    record None() implements ClosingHandoffTurnState {}

    /**
     * {@code CALL_STATE: HANDOFF_READY} was observed; awaiting the first chunk of a bot turn newer
     * than {@code minExclusiveTurnId} until {@code expiresAt}.
     */
    record AwaitingClosingAudio(long minExclusiveTurnId, Instant expiresAt)
            implements ClosingHandoffTurnState {
        public AwaitingClosingAudio {
            if (minExclusiveTurnId < 0L) {
                throw new IllegalArgumentException(
                        "minExclusiveTurnId cannot be negative: " + minExclusiveTurnId);
            }
            Objects.requireNonNull(expiresAt, "expiresAt cannot be null");
        }
    }

    /** Closing {@code HandoffReady} bot turn {@code closingTurnId} is actively streaming. */
    record StreamingClosingAudio(long closingTurnId, Instant expiresAt)
            implements ClosingHandoffTurnState {
        public StreamingClosingAudio {
            if (closingTurnId <= 0L) {
                throw new IllegalArgumentException(
                        "closingTurnId must be positive: " + closingTurnId);
            }
            Objects.requireNonNull(expiresAt, "expiresAt cannot be null");
        }
    }

    /** Closing handoff audio completed, expired, was barged in, or was cut off by operator. */
    record Completed() implements ClosingHandoffTurnState {}
}
