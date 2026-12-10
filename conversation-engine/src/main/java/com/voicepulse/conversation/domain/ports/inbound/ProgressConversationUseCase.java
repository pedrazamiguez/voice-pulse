package com.voicepulse.conversation.domain.ports.inbound;

import com.voicepulse.conversation.domain.statemachine.ConversationSession;
import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import java.util.Optional;

/**
 * Driving (inbound) port for initializing and progressing conversational turns in the conversation
 * engine.
 */
public interface ProgressConversationUseCase {

    /**
     * Initializes or connects a new conversation session.
     *
     * @param callId unique call identifier
     * @param connectedAt timestamp of connection
     * @return initialized conversation session
     */
    ConversationSession startConversation(CallId callId, Instant connectedAt);

    /**
     * Processes a completed user utterance or conversational turn for the given call session.
     *
     * @param callId unique call identifier
     * @param utterance transcribed user speech or intent input
     * @param timestamp timestamp of the turn
     * @return updated conversation session
     */
    ConversationSession progressTurn(CallId callId, String utterance, Instant timestamp);

    /**
     * Terminates an active conversation session and evicts per-session conversational state.
     *
     * @param callId unique call identifier
     * @param reason termination reason
     * @param terminatedAt timestamp of termination
     */
    void terminateConversation(CallId callId, String reason, Instant terminatedAt);

    /**
     * Transitions a session from {@code HandoffReady} to {@code Transferred} once an operator
     * claims the call. Idempotent: unknown sessions and sessions not in {@code HandoffReady} are
     * ignored.
     *
     * @param callId unique call identifier
     * @param operatorId assigned operator identifier
     * @param transferredAt timestamp of transfer
     */
    void transferToOperator(CallId callId, String operatorId, Instant transferredAt);

    /**
     * Retrieves the active conversation session if present.
     *
     * @param callId unique call identifier
     * @return optional containing the active session, or empty if not found
     */
    Optional<ConversationSession> findSession(CallId callId);
}
