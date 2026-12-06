package com.voicepulse.gateway.domain.model;

import com.voicepulse.gateway.domain.exception.IllegalSessionStateException;
import com.voicepulse.gateway.domain.exception.InvalidAudioFrameException;
import com.voicepulse.shared.model.AudioChunk;
import com.voicepulse.shared.model.CallSessionId;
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

    private final ReentrantLock lock = new ReentrantLock();
    private final CallSessionId id;
    private final Instant createdAt;
    private CallSessionState state;
    private long lastSequenceNumber;
    private Instant lastActivityAt;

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
}
