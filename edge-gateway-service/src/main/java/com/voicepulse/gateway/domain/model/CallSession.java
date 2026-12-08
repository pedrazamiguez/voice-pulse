package com.voicepulse.gateway.domain.model;

import com.voicepulse.gateway.domain.exception.IllegalSessionStateException;
import com.voicepulse.gateway.domain.exception.InvalidAudioFrameException;
import com.voicepulse.shared.model.AudioChunk;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Pure domain aggregate managing call session lifecycle transitions and monotonic frame ordering.
 *
 * <p>Contains zero framework dependencies.
 */
public class CallSession {

    private static final Duration CLOSING_AUDIO_ALLOWANCE = Duration.ofSeconds(30);

    private final ReentrantLock lock = new ReentrantLock();
    private final CallSessionId id;
    private final Instant createdAt;
    private CallSessionState state;
    private long lastSequenceNumber;
    private Instant lastActivityAt;
    private ClosingHandoffTurnState closingHandoffTurnState = new ClosingHandoffTurnState.None();
    private long highestObservedBotTurnId;
    private long lastClosedBotTurnId;
    private Instant closingAudioPreserveUntil;

    private CallSession(CallSessionId id, Instant connectedAt) {
        this.id = Objects.requireNonNull(id, "sessionId cannot be null");
        this.createdAt = Objects.requireNonNull(connectedAt, "connectedAt cannot be null");
        this.lastActivityAt = connectedAt;
        this.lastSequenceNumber = -1L;
        this.state = new CallSessionState.Connected(connectedAt);
    }

    /** Factory method creating a new session in {@link CallSessionState.Connected} state. */
    public static CallSession start(CallSessionId id, Instant connectedAt) {
        return new CallSession(id, connectedAt);
    }

    /**
     * Ingests an incoming audio chunk, verifying monotonic sequence order and updating aggregate
     * state.
     *
     * @param chunk incoming audio chunk
     * @throws IllegalSessionStateException if session is terminated
     * @throws InvalidAudioFrameException if sequence number is not strictly monotonic
     * @throws IllegalArgumentException if session ID does not match
     */
    public void acceptChunk(AudioChunk chunk) {
        lock.lock();
        try {
            Objects.requireNonNull(chunk, "chunk cannot be null");

            if (!this.id.equals(chunk.sessionId())) {
                throw new IllegalArgumentException(
                        "Session ID mismatch: expected "
                                + this.id
                                + " but got "
                                + chunk.sessionId());
            }

            if (this.state instanceof CallSessionState.Disconnected) {
                throw new IllegalSessionStateException(
                        "Cannot process audio chunk on terminated session: " + this.id);
            }

            if (chunk.sequenceNumber() <= this.lastSequenceNumber) {
                throw new InvalidAudioFrameException(
                        "Out-of-order sequence number: received "
                                + chunk.sequenceNumber()
                                + ", expected > "
                                + this.lastSequenceNumber);
            }

            this.lastSequenceNumber = chunk.sequenceNumber();
            this.lastActivityAt = chunk.timestamp();

            if (this.state instanceof CallSessionState.Connected) {
                this.state = new CallSessionState.Streaming(chunk.timestamp(), 1L);
            } else if (this.state instanceof CallSessionState.Streaming current) {
                this.state =
                        new CallSessionState.Streaming(
                                current.startedStreamingAt(), current.framesReceived() + 1L);
            } else if (this.state instanceof CallSessionState.Bridged) {
                // Keep Bridged state intact while advancing sequence and activity timestamp
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Transitions an active session into a human operator audio bridge.
     *
     * @param operatorId identifier of the assigned human operator
     * @param bridgeEndpoint WebSocket bridge URI assigned to the operator
     * @param bridgedAt timestamp of reroute activation
     */
    public void rerouteToOperator(String operatorId, String bridgeEndpoint, Instant bridgedAt) {
        lock.lock();
        try {
            if (operatorId == null || operatorId.isBlank()) {
                throw new IllegalArgumentException("operatorId cannot be null or blank");
            }
            if (bridgeEndpoint == null || bridgeEndpoint.isBlank()) {
                throw new IllegalArgumentException("bridgeEndpoint cannot be null or blank");
            }
            Objects.requireNonNull(bridgedAt, "bridgedAt cannot be null");

            if (this.state instanceof CallSessionState.Disconnected disconnected) {
                throw new IllegalSessionStateException(
                        "Cannot reroute terminated session in state Disconnected("
                                + disconnected.reason()
                                + ")");
            }

            if (this.state instanceof CallSessionState.Bridged existing) {
                if (existing.operatorId().equals(operatorId)
                        && existing.bridgeEndpoint().equals(bridgeEndpoint)) {
                    return;
                }
                throw new IllegalSessionStateException(
                        "Session "
                                + id
                                + " is already bridged to operator "
                                + existing.operatorId());
            }

            this.lastActivityAt = bridgedAt;
            this.state = new CallSessionState.Bridged(operatorId, bridgeEndpoint, bridgedAt);
        } finally {
            lock.unlock();
        }
    }

    public boolean isBridged() {
        lock.lock();
        try {
            return this.state instanceof CallSessionState.Bridged;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns whether the session is currently eligible to receive synthesized bot TTS audio
     * frames.
     *
     * @return {@code true} in {@link CallSessionState.Connected} or {@link
     *     CallSessionState.Streaming}, {@code false} in {@link CallSessionState.Bridged} or {@link
     *     CallSessionState.Disconnected}
     */
    public boolean isAcceptingBotAudio() {
        lock.lock();
        try {
            return switch (this.state) {
                case CallSessionState.Connected ignored -> true;
                case CallSessionState.Streaming ignored -> true;
                case CallSessionState.Bridged ignored -> false;
                case CallSessionState.Disconnected ignored -> false;
            };
        } finally {
            lock.unlock();
        }
    }

    public Optional<String> bridgedOperatorId() {
        lock.lock();
        try {
            if (this.state instanceof CallSessionState.Bridged bridged) {
                return Optional.of(bridged.operatorId());
            }
            return Optional.empty();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Marks the session as awaiting its closing {@code HandoffReady} bot TTS turn.
     *
     * @param occurredAt timestamp when {@code CALL_STATE: HANDOFF_READY} was observed
     */
    public void markHandoffReady(Instant occurredAt) {
        lock.lock();
        try {
            Objects.requireNonNull(occurredAt, "occurredAt cannot be null");
            if (this.state instanceof CallSessionState.Disconnected) {
                return;
            }
            if (this.closingHandoffTurnState instanceof ClosingHandoffTurnState.None) {
                this.closingHandoffTurnState =
                        new ClosingHandoffTurnState.AwaitingClosingAudio(
                                this.highestObservedBotTurnId,
                                occurredAt.plus(CLOSING_AUDIO_ALLOWANCE));
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Evaluates whether an outbound bot audio envelope may be delivered to the caller and advances
     * closing-handoff tracking state atomically.
     *
     * @param turnId bot speech turn identifier
     * @param isFinalChunk whether this is the final chunk of {@code turnId}
     * @param hasPcmPayload whether the chunk carries non-empty PCM audio
     * @param now evaluation timestamp
     * @return {@code true} if delivery is permitted
     */
    public boolean canDeliverBotAudio(
            long turnId, boolean isFinalChunk, boolean hasPcmPayload, Instant now) {
        lock.lock();
        try {
            if (turnId < 0L) {
                throw new IllegalArgumentException("turnId cannot be negative: " + turnId);
            }
            Objects.requireNonNull(now, "now cannot be null");

            if (this.state instanceof CallSessionState.Disconnected) {
                return false;
            }

            if (!(this.state instanceof CallSessionState.Bridged)) {
                recordObservedTurn(turnId, isFinalChunk);
                advanceClosingOnActiveSession(turnId, isFinalChunk, hasPcmPayload, now);
                return true;
            }

            return evaluateBridgedClosingAudio(turnId, isFinalChunk, hasPcmPayload, now);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns whether bridge activation should suppress flushing/interrupting caller playback so an
     * in-flight or just-scheduled closing {@code HandoffReady} announcement plays completely.
     *
     * @param now bridge activation timestamp
     * @return {@code true} if closing bot audio playback must be preserved
     */
    public boolean shouldPreserveClosingBotAudioOnBridge(Instant now) {
        lock.lock();
        try {
            Objects.requireNonNull(now, "now cannot be null");
            return switch (this.closingHandoffTurnState) {
                case ClosingHandoffTurnState.None ignored -> false;
                case ClosingHandoffTurnState.AwaitingClosingAudio awaiting ->
                        !expireClosingIfPastDeadline(awaiting.expiresAt(), now);
                case ClosingHandoffTurnState.StreamingClosingAudio streaming ->
                        !expireClosingIfPastDeadline(streaming.expiresAt(), now);
                case ClosingHandoffTurnState.Completed ignored ->
                        this.closingAudioPreserveUntil != null
                                && !now.isAfter(this.closingAudioPreserveUntil);
            };
        } finally {
            lock.unlock();
        }
    }

    /**
     * Cancels any pending or active closing {@code HandoffReady} playback upon caller barge-in.
     *
     * @return {@code true} if an active or pending closing handoff turn was cancelled
     */
    public boolean cancelClosingHandoffOnBargeIn() {
        lock.lock();
        try {
            if (this.state instanceof CallSessionState.Disconnected) {
                return false;
            }
            if (this.closingHandoffTurnState instanceof ClosingHandoffTurnState.AwaitingClosingAudio
                    || this.closingHandoffTurnState
                            instanceof ClosingHandoffTurnState.StreamingClosingAudio) {
                this.closingHandoffTurnState = new ClosingHandoffTurnState.Completed();
                this.closingAudioPreserveUntil = null;
                return true;
            }
            return false;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Terminates any remaining closing-audio allowance once live operator speech begins.
     *
     * @return {@code true} if a pending, active, or preserved closing window was terminated
     */
    public boolean completeClosingHandoffAudioOnOperatorSpeech() {
        lock.lock();
        try {
            boolean hadActiveWindow =
                    this.closingHandoffTurnState
                                    instanceof ClosingHandoffTurnState.AwaitingClosingAudio
                            || this.closingHandoffTurnState
                                    instanceof ClosingHandoffTurnState.StreamingClosingAudio
                            || this.closingAudioPreserveUntil != null;
            if (!hadActiveWindow) {
                return false;
            }
            this.closingHandoffTurnState = new ClosingHandoffTurnState.Completed();
            this.closingAudioPreserveUntil = null;
            return true;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Terminates the call session with the given reason.
     *
     * @param reason reason for disconnection
     * @param disconnectedAt timestamp of disconnection
     */
    public void terminate(DisconnectReason reason, Instant disconnectedAt) {
        lock.lock();
        try {
            Objects.requireNonNull(reason, "reason cannot be null");
            Objects.requireNonNull(disconnectedAt, "disconnectedAt cannot be null");

            if (this.state instanceof CallSessionState.Disconnected) {
                return; // Idempotent
            }

            this.lastActivityAt = disconnectedAt;
            this.state = new CallSessionState.Disconnected(disconnectedAt, reason);
            this.closingHandoffTurnState = new ClosingHandoffTurnState.Completed();
            this.closingAudioPreserveUntil = null;
        } finally {
            lock.unlock();
        }
    }

    public CallSessionId id() {
        return id;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public CallSessionState state() {
        lock.lock();
        try {
            return state;
        } finally {
            lock.unlock();
        }
    }

    public long lastSequenceNumber() {
        lock.lock();
        try {
            return lastSequenceNumber;
        } finally {
            lock.unlock();
        }
    }

    public Instant lastActivityAt() {
        lock.lock();
        try {
            return lastActivityAt;
        } finally {
            lock.unlock();
        }
    }

    public ClosingHandoffTurnState closingHandoffTurnState() {
        lock.lock();
        try {
            return closingHandoffTurnState;
        } finally {
            lock.unlock();
        }
    }

    public long highestObservedBotTurnId() {
        lock.lock();
        try {
            return highestObservedBotTurnId;
        } finally {
            lock.unlock();
        }
    }

    public long lastClosedBotTurnId() {
        lock.lock();
        try {
            return lastClosedBotTurnId;
        } finally {
            lock.unlock();
        }
    }

    private void recordObservedTurn(long turnId, boolean isFinalChunk) {
        if (turnId > this.highestObservedBotTurnId) {
            this.highestObservedBotTurnId = turnId;
        }
        if (isFinalChunk && turnId > this.lastClosedBotTurnId) {
            this.lastClosedBotTurnId = turnId;
        }
    }

    private void advanceClosingOnActiveSession(
            long turnId, boolean isFinalChunk, boolean hasPcmPayload, Instant now) {
        switch (this.closingHandoffTurnState) {
            case ClosingHandoffTurnState.None ignored -> {}
            case ClosingHandoffTurnState.Completed ignored -> {}
            case ClosingHandoffTurnState.AwaitingClosingAudio awaiting ->
                    advanceAwaitingClosingAudio(awaiting, turnId, isFinalChunk, hasPcmPayload, now);
            case ClosingHandoffTurnState.StreamingClosingAudio streaming ->
                    advanceStreamingClosingAudio(
                            streaming, turnId, isFinalChunk, hasPcmPayload, now);
        }
    }

    private boolean evaluateBridgedClosingAudio(
            long turnId, boolean isFinalChunk, boolean hasPcmPayload, Instant now) {
        return switch (this.closingHandoffTurnState) {
            case ClosingHandoffTurnState.None ignored -> false;
            case ClosingHandoffTurnState.Completed ignored -> false;
            case ClosingHandoffTurnState.AwaitingClosingAudio awaiting ->
                    advanceAwaitingClosingAudio(awaiting, turnId, isFinalChunk, hasPcmPayload, now);
            case ClosingHandoffTurnState.StreamingClosingAudio streaming ->
                    advanceStreamingClosingAudio(
                            streaming, turnId, isFinalChunk, hasPcmPayload, now);
        };
    }

    private boolean advanceAwaitingClosingAudio(
            ClosingHandoffTurnState.AwaitingClosingAudio awaiting,
            long turnId,
            boolean isFinalChunk,
            boolean hasPcmPayload,
            Instant now) {
        if (expireClosingIfPastDeadline(awaiting.expiresAt(), now)) {
            return false;
        }
        if (turnId <= awaiting.minExclusiveTurnId()
                || turnId <= this.lastClosedBotTurnId && !isFinalChunk) {
            return false;
        }
        if (!hasPcmPayload && !isFinalChunk) {
            return false;
        }
        recordObservedTurn(turnId, isFinalChunk);
        if (isFinalChunk) {
            this.closingHandoffTurnState = new ClosingHandoffTurnState.Completed();
            this.closingAudioPreserveUntil =
                    hasPcmPayload ? now.plus(CLOSING_AUDIO_ALLOWANCE) : null;
            return true;
        }
        this.closingHandoffTurnState =
                new ClosingHandoffTurnState.StreamingClosingAudio(turnId, awaiting.expiresAt());
        return true;
    }

    private boolean advanceStreamingClosingAudio(
            ClosingHandoffTurnState.StreamingClosingAudio streaming,
            long turnId,
            boolean isFinalChunk,
            boolean hasPcmPayload,
            Instant now) {
        if (expireClosingIfPastDeadline(streaming.expiresAt(), now)) {
            return false;
        }
        if (turnId != streaming.closingTurnId()) {
            return false;
        }
        if (isFinalChunk) {
            recordObservedTurn(turnId, true);
            this.closingHandoffTurnState = new ClosingHandoffTurnState.Completed();
            this.closingAudioPreserveUntil = now.plus(CLOSING_AUDIO_ALLOWANCE);
        }
        return true;
    }

    private boolean expireClosingIfPastDeadline(Instant expiresAt, Instant now) {
        if (now.isAfter(expiresAt)) {
            this.closingHandoffTurnState = new ClosingHandoffTurnState.Completed();
            this.closingAudioPreserveUntil = null;
            return true;
        }
        return false;
    }
}
