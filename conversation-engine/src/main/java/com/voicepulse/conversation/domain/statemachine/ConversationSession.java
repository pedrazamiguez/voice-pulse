package com.voicepulse.conversation.domain.statemachine;

import com.voicepulse.conversation.domain.event.BargeInDetected;
import com.voicepulse.conversation.domain.event.CallStateTransitioned;
import com.voicepulse.conversation.domain.event.ConversationDomainEvent;
import com.voicepulse.conversation.domain.event.TranscriptTurnRecorded;
import com.voicepulse.conversation.domain.event.TurnCompleted;
import com.voicepulse.conversation.domain.exception.IllegalConversationStateException;
import com.voicepulse.conversation.domain.model.AirlineDisruptionTicket;
import com.voicepulse.conversation.domain.model.ConversationTurn;
import com.voicepulse.conversation.domain.model.CustomerProfile;
import com.voicepulse.conversation.domain.model.TranscriptSpeaker;
import com.voicepulse.conversation.domain.vad.TurnPhase;
import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Pure domain aggregate root orchestrating conversational state transitions, turn counters,
 * barge-in detection, live transcript capture, and domain event accumulation for the SkyWay
 * Airlines Disruption Hotline.
 *
 * <p>Enforces strict transition guards per RFC-0003 and disruption-hotline-state-machine.md with
 * zero framework contamination.
 */
public class ConversationSession {

    private static final CallStateTransitionGuard TRANSITION_GUARD = new CallStateTransitionGuard();

    private final ReentrantLock lock = new ReentrantLock();
    private final CallId callId;
    private final Instant createdAt;
    private final List<ConversationDomainEvent> domainEvents;
    private final ConversationTranscript transcript;
    private CallSessionState state;
    private TurnPhase turnPhase;
    private int turnCount;
    private Instant lastActivityAt;
    private CustomerProfile customerProfile;
    private AirlineDisruptionTicket disruptionTicket;
    private String lastBotPrompt;
    private long lastTurnLatencyNanos;

    private ConversationSession(CallId callId, Instant connectedAt) {
        this.callId = Objects.requireNonNull(callId, "callId cannot be null");
        this.createdAt = Objects.requireNonNull(connectedAt, "connectedAt cannot be null");
        this.lastActivityAt = connectedAt;
        this.state = new CallSessionState.Connected(connectedAt);
        this.turnPhase = TurnPhase.LISTENING;
        this.turnCount = 0;
        this.domainEvents = new ArrayList<>();
        this.transcript = new ConversationTranscript();
    }

    /** Factory method creating a new conversation session in {@link CallSessionState.Connected}. */
    public static ConversationSession start(CallId callId, Instant connectedAt) {
        return new ConversationSession(callId, connectedAt);
    }

    /**
     * Transitions session to {@link CallSessionState.Greeting}.
     *
     * @param greetedAt timestamp of greeting prompt
     * @throws IllegalConversationStateException if current state is not Connected
     */
    public void greet(Instant greetedAt) {
        lock.lock();
        try {
            Objects.requireNonNull(greetedAt, "greetedAt cannot be null");
            TRANSITION_GUARD.assertNotTerminated(this.callId, this.state, "greet");
            TRANSITION_GUARD.assertCanGreet(this.state);
            transitionTo(new CallSessionState.Greeting(greetedAt), greetedAt);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Transitions session to {@link CallSessionState.CollectingPassengerDetails}.
     *
     * @param attemptCount current collection attempt number (>= 1)
     * @throws IllegalConversationStateException if current state does not allow detail collection
     */
    public void promptPassengerDetails(int attemptCount) {
        lock.lock();
        try {
            TRANSITION_GUARD.assertNotTerminated(this.callId, this.state, "promptPassengerDetails");
            TRANSITION_GUARD.assertCanPromptPassengerDetails(this.state);
            transitionTo(
                    new CallSessionState.CollectingPassengerDetails(attemptCount),
                    this.lastActivityAt);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Transitions session to {@link CallSessionState.AwaitingBookingConfirmation}.
     *
     * @param transcribedPnr candidate 6-character PNR string
     * @param promptedAt timestamp when acoustic prompt was issued
     * @throws IllegalConversationStateException if current state is not CollectingPassengerDetails
     */
    public void awaitBookingConfirmation(String transcribedPnr, Instant promptedAt) {
        lock.lock();
        try {
            Objects.requireNonNull(transcribedPnr, "transcribedPnr cannot be null");
            Objects.requireNonNull(promptedAt, "promptedAt cannot be null");
            TRANSITION_GUARD.assertNotTerminated(
                    this.callId, this.state, "awaitBookingConfirmation");
            TRANSITION_GUARD.assertCanAwaitBookingConfirmation(this.state);
            transitionTo(
                    new CallSessionState.AwaitingBookingConfirmation(transcribedPnr, promptedAt),
                    promptedAt);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Transitions session to {@link CallSessionState.DisruptionTriage} upon acoustic verification.
     *
     * @param pnr verified 6-character PNR
     * @param customerName passenger full name
     * @param flightNumber disrupted flight number
     * @param triagedAt timestamp of triage commencement
     * @throws IllegalConversationStateException if current state is not AwaitingBookingConfirmation
     */
    public void confirmBooking(
            String pnr, String customerName, String flightNumber, Instant triagedAt) {
        lock.lock();
        try {
            Objects.requireNonNull(pnr, "pnr cannot be null");
            Objects.requireNonNull(customerName, "customerName cannot be null");
            Objects.requireNonNull(flightNumber, "flightNumber cannot be null");
            Objects.requireNonNull(triagedAt, "triagedAt cannot be null");
            TRANSITION_GUARD.assertNotTerminated(this.callId, this.state, "confirmBooking");
            TRANSITION_GUARD.assertCanConfirmBooking(this.state);
            transitionTo(
                    new CallSessionState.DisruptionTriage(
                            pnr, customerName, flightNumber, triagedAt),
                    triagedAt);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Transitions session to {@link CallSessionState.DisruptionTriage} upon acoustic verification
     * and successful CRM lookup, attaching the resolved {@link CustomerProfile}.
     *
     * @param profile resolved passenger profile and active disrupted itinerary
     * @param triagedAt timestamp of triage commencement
     * @throws IllegalConversationStateException if current state is not AwaitingBookingConfirmation
     */
    public void confirmBooking(CustomerProfile profile, Instant triagedAt) {
        lock.lock();
        try {
            Objects.requireNonNull(profile, "profile cannot be null");
            Objects.requireNonNull(triagedAt, "triagedAt cannot be null");
            TRANSITION_GUARD.assertNotTerminated(this.callId, this.state, "confirmBooking");
            TRANSITION_GUARD.assertCanConfirmBooking(this.state);
            this.customerProfile = profile;
            transitionTo(
                    new CallSessionState.DisruptionTriage(
                            profile.pnr().value(),
                            profile.customerName(),
                            profile.activeItinerary().flightNumber().value(),
                            triagedAt),
                    triagedAt);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Associates a compiled disruption ticket with this conversation session.
     *
     * @param ticket immutable disruption ticket
     * @throws IllegalConversationStateException if session is terminated
     * @throws IllegalArgumentException if ticket callId does not match session
     */
    public void attachDisruptionTicket(AirlineDisruptionTicket ticket) {
        lock.lock();
        try {
            Objects.requireNonNull(ticket, "ticket cannot be null");
            TRANSITION_GUARD.assertNotTerminated(this.callId, this.state, "attachDisruptionTicket");

            if (!this.callId.value().equals(ticket.callId())) {
                throw new IllegalArgumentException(
                        "Ticket callId "
                                + ticket.callId()
                                + " does not match session callId "
                                + this.callId.value());
            }

            this.disruptionTicket = ticket;
            this.lastActivityAt = ticket.updatedAt();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Transitions session to {@link CallSessionState.HandoffReady}.
     *
     * @param ticketId compiled ticket identifier
     * @param targetSkillGroup operator queue destination
     * @throws IllegalConversationStateException if current state is not DisruptionTriage
     */
    public void prepareHandoff(String ticketId, String targetSkillGroup) {
        lock.lock();
        try {
            Objects.requireNonNull(ticketId, "ticketId cannot be null");
            Objects.requireNonNull(targetSkillGroup, "targetSkillGroup cannot be null");
            TRANSITION_GUARD.assertNotTerminated(this.callId, this.state, "prepareHandoff");
            TRANSITION_GUARD.assertCanPrepareHandoff(this.state);
            transitionTo(
                    new CallSessionState.HandoffReady(ticketId, targetSkillGroup),
                    this.lastActivityAt);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Transitions session to {@link CallSessionState.Transferred}.
     *
     * @param operatorId assigned human operator identifier
     * @param transferredAt timestamp of transfer
     * @throws IllegalConversationStateException if current state is not HandoffReady
     */
    public void transferToOperator(String operatorId, Instant transferredAt) {
        lock.lock();
        try {
            Objects.requireNonNull(operatorId, "operatorId cannot be null");
            Objects.requireNonNull(transferredAt, "transferredAt cannot be null");
            TRANSITION_GUARD.assertNotTerminated(this.callId, this.state, "transferToOperator");
            TRANSITION_GUARD.assertCanTransferToOperator(this.state);
            transitionTo(
                    new CallSessionState.Transferred(operatorId, transferredAt), transferredAt);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Concludes or aborts the session, transitioning to {@link CallSessionState.Terminated}.
     *
     * <p>Idempotent if session is already terminated.
     *
     * @param reason cancellation or completion reason
     * @param terminatedAt timestamp of termination
     */
    public void terminate(String reason, Instant terminatedAt) {
        lock.lock();
        try {
            Objects.requireNonNull(reason, "reason cannot be null");
            Objects.requireNonNull(terminatedAt, "terminatedAt cannot be null");

            if (this.state instanceof CallSessionState.Terminated) {
                return;
            }

            transitionTo(new CallSessionState.Terminated(reason, terminatedAt), terminatedAt);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Records a completed conversational turn, incrementing turn count and emitting {@link
     * TurnCompleted}.
     *
     * @param timestamp timestamp when turn completed
     * @throws IllegalConversationStateException if session is terminated
     */
    public void recordTurn(Instant timestamp) {
        lock.lock();
        try {
            Objects.requireNonNull(timestamp, "timestamp cannot be null");
            TRANSITION_GUARD.assertNotTerminated(this.callId, this.state, "recordTurn");

            this.turnCount++;
            this.turnPhase = TurnPhase.LISTENING;
            this.lastActivityAt = timestamp;
            this.domainEvents.add(
                    new TurnCompleted(this.callId, this.turnCount, this.state, timestamp));
        } finally {
            lock.unlock();
        }
    }

    /**
     * Records a spoken caller utterance into the ordered session transcript and emits {@link
     * TranscriptTurnRecorded}.
     *
     * @param text transcribed caller utterance (non-blank)
     * @param timestamp UTC timestamp of caller utterance
     * @return recorded immutable {@link ConversationTurn}
     */
    public ConversationTurn recordCallerUtterance(String text, Instant timestamp) {
        return appendTranscriptTurn(
                TranscriptSpeaker.CALLER, text, timestamp, "recordCallerUtterance");
    }

    /**
     * Records a synthesized bot utterance into the ordered session transcript and emits {@link
     * TranscriptTurnRecorded}.
     *
     * @param text synthesized bot response (non-blank)
     * @param timestamp UTC timestamp of bot utterance
     * @return recorded immutable {@link ConversationTurn}
     */
    public ConversationTurn recordBotUtterance(String text, Instant timestamp) {
        return appendTranscriptTurn(TranscriptSpeaker.BOT, text, timestamp, "recordBotUtterance");
    }

    /**
     * Marks the commencement of an active agent speech playback turn.
     *
     * @param timestamp timestamp when agent speech started
     * @throws IllegalConversationStateException if session is terminated
     */
    public void startBotTurn(Instant timestamp) {
        lock.lock();
        try {
            Objects.requireNonNull(timestamp, "timestamp cannot be null");
            TRANSITION_GUARD.assertNotTerminated(this.callId, this.state, "startBotTurn");

            this.turnPhase = TurnPhase.BOT_SPEAKING;
            this.lastActivityAt = timestamp;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Marks normal completion of bot speech playback, transitioning turn phase to {@link
     * TurnPhase#LISTENING}.
     *
     * @param timestamp timestamp when agent speech completed
     * @throws IllegalConversationStateException if session is terminated
     */
    public void completeBotTurn(Instant timestamp) {
        lock.lock();
        try {
            Objects.requireNonNull(timestamp, "timestamp cannot be null");
            TRANSITION_GUARD.assertNotTerminated(this.callId, this.state, "completeBotTurn");

            this.turnPhase = TurnPhase.LISTENING;
            this.lastActivityAt = timestamp;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Records the synthesized bot prompt and deterministic execution duration for the latest turn.
     *
     * @param prompt synthesized bot response text
     * @param executionDurationNanos execution duration in nanoseconds
     * @throws IllegalConversationStateException if session is terminated
     */
    public void recordBotPrompt(String prompt, long executionDurationNanos) {
        lock.lock();
        try {
            Objects.requireNonNull(prompt, "prompt cannot be null");
            if (executionDurationNanos < 0L) {
                throw new IllegalArgumentException(
                        "executionDurationNanos cannot be negative: " + executionDurationNanos);
            }
            TRANSITION_GUARD.assertNotTerminated(this.callId, this.state, "recordBotPrompt");

            this.lastBotPrompt = prompt;
            this.lastTurnLatencyNanos = executionDurationNanos;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Records a detected caller barge-in during bot playback, aborting the active bot turn,
     * resetting turn phase to {@link TurnPhase#LISTENING}, and emitting {@link BargeInDetected}.
     *
     * @param timestamp timestamp when barge-in was detected
     * @throws IllegalConversationStateException if session is terminated
     */
    public void recordBargeIn(Instant timestamp) {
        lock.lock();
        try {
            Objects.requireNonNull(timestamp, "timestamp cannot be null");
            TRANSITION_GUARD.assertNotTerminated(this.callId, this.state, "recordBargeIn");

            CallSessionState stateAtBargeIn = this.state;
            this.turnPhase = TurnPhase.LISTENING;
            this.lastActivityAt = timestamp;
            this.domainEvents.add(new BargeInDetected(this.callId, stateAtBargeIn, timestamp));

            if (stateAtBargeIn instanceof CallSessionState.Greeting) {
                transitionTo(new CallSessionState.CollectingPassengerDetails(1), timestamp);
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Atomically extracts and drains all uncommitted domain events.
     *
     * @return immutable copy of uncommitted domain events
     */
    public List<ConversationDomainEvent> pollDomainEvents() {
        lock.lock();
        try {
            List<ConversationDomainEvent> events = List.copyOf(this.domainEvents);
            this.domainEvents.clear();
            return events;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns an immutable chronological snapshot of all recorded conversation transcript turns.
     */
    public List<ConversationTurn> transcript() {
        lock.lock();
        try {
            return this.transcript.snapshot();
        } finally {
            lock.unlock();
        }
    }

    public CallId callId() {
        return this.callId;
    }

    public Instant createdAt() {
        return this.createdAt;
    }

    public CallSessionState state() {
        lock.lock();
        try {
            return this.state;
        } finally {
            lock.unlock();
        }
    }

    public TurnPhase turnPhase() {
        lock.lock();
        try {
            return this.turnPhase;
        } finally {
            lock.unlock();
        }
    }

    public int turnCount() {
        lock.lock();
        try {
            return this.turnCount;
        } finally {
            lock.unlock();
        }
    }

    public Instant lastActivityAt() {
        lock.lock();
        try {
            return this.lastActivityAt;
        } finally {
            lock.unlock();
        }
    }

    public Optional<CustomerProfile> customerProfile() {
        lock.lock();
        try {
            return Optional.ofNullable(this.customerProfile);
        } finally {
            lock.unlock();
        }
    }

    public Optional<AirlineDisruptionTicket> disruptionTicket() {
        lock.lock();
        try {
            return Optional.ofNullable(this.disruptionTicket);
        } finally {
            lock.unlock();
        }
    }

    public Optional<String> lastBotPrompt() {
        lock.lock();
        try {
            return Optional.ofNullable(this.lastBotPrompt);
        } finally {
            lock.unlock();
        }
    }

    public long lastTurnLatencyNanos() {
        lock.lock();
        try {
            return this.lastTurnLatencyNanos;
        } finally {
            lock.unlock();
        }
    }

    public boolean isTerminated() {
        lock.lock();
        try {
            return this.state instanceof CallSessionState.Terminated;
        } finally {
            lock.unlock();
        }
    }

    private ConversationTurn appendTranscriptTurn(
            TranscriptSpeaker speaker, String text, Instant timestamp, String operation) {
        lock.lock();
        try {
            Objects.requireNonNull(text, "text cannot be null");
            Objects.requireNonNull(timestamp, "timestamp cannot be null");
            TRANSITION_GUARD.assertNotTerminated(this.callId, this.state, operation);

            ConversationTurn turn = this.transcript.append(speaker, text, timestamp);
            this.lastActivityAt = timestamp;
            this.domainEvents.add(new TranscriptTurnRecorded(this.callId, turn, timestamp));
            return turn;
        } finally {
            lock.unlock();
        }
    }

    private void transitionTo(CallSessionState newState, Instant timestamp) {
        CallSessionState oldState = this.state;
        this.state = newState;
        this.lastActivityAt = timestamp;
        this.domainEvents.add(
                new CallStateTransitioned(this.callId, oldState, newState, timestamp));
    }
}
