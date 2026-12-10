package com.voicepulse.shared.event;

import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import java.util.Objects;

/**
 * Signaling event carrying real-time call-state telemetry, live spoken captions, or operator
 * handoff connection status toward the caller Softphone via {@code telephony.calls.control}.
 *
 * <p>Partitioned strictly by {@link CallId#toString()}.
 */
public record CallTelemetrySignal(
        CallId callId,
        long sequenceNumber,
        Instant timestamp,
        CallTelemetryType telemetryType,
        String state,
        String speaker,
        String text)
        implements CallControlEnvelope {

    private static final String BOT_SPEAKER = "BOT";
    private static final String CALLER_SPEAKER = "CALLER";
    private static final String HANDOFF_QUEUED_STATE = "QUEUED";
    private static final String HANDOFF_CONNECTED_STATE = "HANDOFF_CONNECTED";
    private static final String HANDOFF_COMPLETED_STATE = "COMPLETED";
    private static final String DEFAULT_HANDOFF_COMPLETED_TEXT = "Operator handoff completed";

    public CallTelemetrySignal {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(timestamp, "timestamp cannot be null");
        Objects.requireNonNull(telemetryType, "telemetryType cannot be null");

        if (sequenceNumber < 0) {
            throw new IllegalArgumentException(
                    "sequenceNumber cannot be negative: " + sequenceNumber);
        }

        state = normalizeOptional(state);
        speaker = normalizeOptional(speaker);
        text = normalizeOptional(text);

        switch (telemetryType) {
            case CALL_STATE -> requireNonBlank(state, "state");
            case BOT_TRANSCRIPT, USER_TRANSCRIPT -> requireNonBlank(text, "text");
            case HANDOFF_QUEUED -> requireNonBlank(state, "state");
            case HANDOFF_CONNECTED, HANDOFF_COMPLETED -> requireNonBlank(speaker, "speaker");
        }
    }

    /** Creates a call-state transition telemetry signal. */
    public static CallTelemetrySignal callState(
            CallId callId, long sequenceNumber, Instant timestamp, String state) {
        return new CallTelemetrySignal(
                callId, sequenceNumber, timestamp, CallTelemetryType.CALL_STATE, state, null, null);
    }

    /** Creates a bot spoken-transcript caption signal. */
    public static CallTelemetrySignal botTranscript(
            CallId callId, long sequenceNumber, Instant timestamp, String text) {
        return new CallTelemetrySignal(
                callId,
                sequenceNumber,
                timestamp,
                CallTelemetryType.BOT_TRANSCRIPT,
                null,
                BOT_SPEAKER,
                text);
    }

    /** Creates a caller spoken-transcript caption signal. */
    public static CallTelemetrySignal userTranscript(
            CallId callId, long sequenceNumber, Instant timestamp, String text) {
        return new CallTelemetrySignal(
                callId,
                sequenceNumber,
                timestamp,
                CallTelemetryType.USER_TRANSCRIPT,
                null,
                CALLER_SPEAKER,
                text);
    }

    /**
     * Creates a caller-facing queued-handoff telemetry signal emitted when no operator is
     * immediately available.
     */
    public static CallTelemetrySignal handoffQueued(
            CallId callId, long sequenceNumber, Instant timestamp, int queuePosition) {
        if (queuePosition < 0) {
            throw new IllegalArgumentException(
                    "queuePosition cannot be negative: " + queuePosition);
        }
        return new CallTelemetrySignal(
                callId,
                sequenceNumber,
                timestamp,
                CallTelemetryType.HANDOFF_QUEUED,
                HANDOFF_QUEUED_STATE,
                BOT_SPEAKER,
                "All operators are busy. Please hold, position " + (queuePosition + 1) + ".");
    }

    /** Creates an operator handoff connection telemetry signal. */
    public static CallTelemetrySignal handoffConnected(
            CallId callId, long sequenceNumber, Instant timestamp, String operatorId) {
        String normalizedOperator = requireNonBlank(normalizeOptional(operatorId), "operatorId");
        return new CallTelemetrySignal(
                callId,
                sequenceNumber,
                timestamp,
                CallTelemetryType.HANDOFF_CONNECTED,
                HANDOFF_CONNECTED_STATE,
                normalizedOperator,
                "Connected to operator " + normalizedOperator);
    }

    /** Creates an operator handoff completion telemetry signal. */
    public static CallTelemetrySignal handoffCompleted(
            CallId callId,
            long sequenceNumber,
            Instant timestamp,
            String operatorId,
            String resolutionNotes) {
        String normalizedOperator = requireNonBlank(normalizeOptional(operatorId), "operatorId");
        String normalizedNotes = normalizeOptional(resolutionNotes);
        String text = normalizedNotes != null ? normalizedNotes : DEFAULT_HANDOFF_COMPLETED_TEXT;
        return new CallTelemetrySignal(
                callId,
                sequenceNumber,
                timestamp,
                CallTelemetryType.HANDOFF_COMPLETED,
                HANDOFF_COMPLETED_STATE,
                normalizedOperator,
                text);
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String requireNonBlank(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName + " cannot be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " cannot be blank");
        }
        return value;
    }
}
