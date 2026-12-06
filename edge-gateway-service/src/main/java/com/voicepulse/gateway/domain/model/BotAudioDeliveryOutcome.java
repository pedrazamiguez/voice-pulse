package com.voicepulse.gateway.domain.model;

import com.voicepulse.shared.model.CallSessionId;
import java.util.Objects;

/**
 * Pure domain outcome representing the result of attempting to deliver a synthesized outbound bot
 * audio chunk to a caller session.
 */
public sealed interface BotAudioDeliveryOutcome
        permits BotAudioDeliveryOutcome.Delivered,
                BotAudioDeliveryOutcome.PreemptedByBridge,
                BotAudioDeliveryOutcome.SessionTerminated,
                BotAudioDeliveryOutcome.SessionNotFound,
                BotAudioDeliveryOutcome.EmptySentinelIgnored,
                BotAudioDeliveryOutcome.TransportUnavailable {

    /** Audio frame was accepted and queued for WebSocket delivery to the caller. */
    record Delivered(CallSessionId sessionId, long turnId, long sequenceNumber, int byteCount)
            implements BotAudioDeliveryOutcome {

        public Delivered {
            Objects.requireNonNull(sessionId, "sessionId cannot be null");
            if (turnId < 0) {
                throw new IllegalArgumentException("turnId cannot be negative: " + turnId);
            }
            if (sequenceNumber < 0) {
                throw new IllegalArgumentException(
                        "sequenceNumber cannot be negative: " + sequenceNumber);
            }
            if (byteCount <= 0) {
                throw new IllegalArgumentException("byteCount must be positive: " + byteCount);
            }
        }
    }

    /** Bot audio frame was preempted because the session is bridged to a human operator. */
    record PreemptedByBridge(CallSessionId sessionId, String operatorId)
            implements BotAudioDeliveryOutcome {

        public PreemptedByBridge {
            Objects.requireNonNull(sessionId, "sessionId cannot be null");
            if (operatorId == null || operatorId.isBlank()) {
                throw new IllegalArgumentException("operatorId cannot be null or blank");
            }
        }
    }

    /** Bot audio frame was ignored because the call session has already terminated. */
    record SessionTerminated(CallSessionId sessionId) implements BotAudioDeliveryOutcome {

        public SessionTerminated {
            Objects.requireNonNull(sessionId, "sessionId cannot be null");
        }
    }

    /** Bot audio frame was ignored because no call session exists for the target call ID. */
    record SessionNotFound(CallSessionId sessionId) implements BotAudioDeliveryOutcome {

        public SessionNotFound {
            Objects.requireNonNull(sessionId, "sessionId cannot be null");
        }
    }

    /** Zero-byte end-of-turn sentinel chunk was ignored without allocating transport buffers. */
    record EmptySentinelIgnored(CallSessionId sessionId, long turnId, long sequenceNumber)
            implements BotAudioDeliveryOutcome {

        public EmptySentinelIgnored {
            Objects.requireNonNull(sessionId, "sessionId cannot be null");
        }
    }

    /** Session is active, but the caller WebSocket transport is currently unavailable or full. */
    record TransportUnavailable(CallSessionId sessionId) implements BotAudioDeliveryOutcome {

        public TransportUnavailable {
            Objects.requireNonNull(sessionId, "sessionId cannot be null");
        }
    }
}
