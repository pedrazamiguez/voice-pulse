package com.voicepulse.conversation.application.registry;

import com.voicepulse.conversation.domain.statemachine.CallSessionState;
import com.voicepulse.conversation.domain.vad.BargeInEvaluationResult;
import com.voicepulse.conversation.domain.vad.BargeInGate;
import com.voicepulse.conversation.domain.vad.BargeInGateConfig;
import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Thread-safe SRP registry coordinator managing per-call {@link BargeInGate} lifecycles.
 *
 * <p>Decouples per-call barge-in gate state tracking and cleanup on hangup from {@link
 * ConversationSessionRegistry} and {@link
 * com.voicepulse.conversation.application.service.ConversationOrchestratorService}.
 */
@Component
@RequiredArgsConstructor
public class BargeInGateRegistry {

    private static final String CALL_ID_NON_NULL = "callId cannot be null";

    private final @NonNull BargeInGateConfig gateConfig;
    private final ConcurrentHashMap<CallId, BargeInGate> gates = new ConcurrentHashMap<>(4096);

    /**
     * Evaluates a single-frame barge-in detection result against the call's {@link BargeInGate}.
     *
     * @param callId unique call identifier
     * @param evaluation per-frame barge-in evaluation result
     * @param sessionState current call session lifecycle state
     * @param chunkTimestamp timestamp of the evaluated audio chunk
     * @return {@code true} only when outside the greeting grace period and sustained speech onset
     *     is confirmed
     */
    public boolean evaluate(
            CallId callId,
            BargeInEvaluationResult evaluation,
            CallSessionState sessionState,
            Instant chunkTimestamp) {
        Objects.requireNonNull(callId, CALL_ID_NON_NULL);
        Objects.requireNonNull(evaluation, "evaluation cannot be null");
        Objects.requireNonNull(sessionState, "sessionState cannot be null");
        Objects.requireNonNull(chunkTimestamp, "chunkTimestamp cannot be null");

        BargeInGate gate = gates.computeIfAbsent(callId, id -> new BargeInGate(gateConfig));
        return gate.evaluate(evaluation, sessionState, chunkTimestamp);
    }

    /**
     * Checks whether {@code chunkTimestamp} falls within the call's configured greeting grace
     * period without mutating gate frame state.
     *
     * @param callId unique call identifier
     * @param sessionState current call session lifecycle state
     * @param chunkTimestamp timestamp of the evaluated audio chunk
     * @return {@code true} if the chunk falls inside the active greeting grace period
     */
    public boolean isWithinGracePeriod(
            CallId callId, CallSessionState sessionState, Instant chunkTimestamp) {
        Objects.requireNonNull(callId, CALL_ID_NON_NULL);
        Objects.requireNonNull(sessionState, "sessionState cannot be null");
        Objects.requireNonNull(chunkTimestamp, "chunkTimestamp cannot be null");

        BargeInGate gate = gates.get(callId);
        if (gate != null) {
            return gate.isWithinGracePeriod(sessionState, chunkTimestamp);
        }
        return new BargeInGate(gateConfig).isWithinGracePeriod(sessionState, chunkTimestamp);
    }

    /**
     * Resets consecutive speech frame accumulation for the given call without evicting its gate
     * instance.
     *
     * @param callId unique call identifier
     */
    public void reset(CallId callId) {
        Objects.requireNonNull(callId, CALL_ID_NON_NULL);
        BargeInGate gate = gates.get(callId);
        if (gate != null) {
            gate.reset();
        }
    }

    /**
     * Resets and evicts the barge-in gate for a terminated call.
     *
     * @param callId unique call identifier
     */
    public void remove(CallId callId) {
        Objects.requireNonNull(callId, CALL_ID_NON_NULL);
        BargeInGate removed = gates.remove(callId);
        if (removed != null) {
            removed.reset();
        }
    }

    /** Returns the current consecutive speech frame count tracked for the given call. */
    public int consecutiveSpeechFrames(CallId callId) {
        Objects.requireNonNull(callId, CALL_ID_NON_NULL);
        BargeInGate gate = gates.get(callId);
        return (gate != null) ? gate.consecutiveSpeechFrames() : 0;
    }

    /** Returns the number of active per-call barge-in gates currently tracked. */
    public int activeGateCount() {
        return gates.size();
    }
}
