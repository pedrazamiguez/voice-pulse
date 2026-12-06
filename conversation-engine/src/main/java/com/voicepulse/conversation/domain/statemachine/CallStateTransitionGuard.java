package com.voicepulse.conversation.domain.statemachine;

import com.voicepulse.conversation.domain.exception.IllegalConversationStateException;
import com.voicepulse.shared.model.CallId;

/**
 * Pure domain state transition guard enforcing RFC-0003 finite state machine preconditions for
 * {@link ConversationSession}.
 */
final class CallStateTransitionGuard {

    void assertNotTerminated(CallId callId, CallSessionState state, String operation) {
        if (state instanceof CallSessionState.Terminated) {
            throw new IllegalConversationStateException(
                    "Cannot execute '"
                            + operation
                            + "' on terminated conversation session: "
                            + callId);
        }
    }

    void assertCanGreet(CallSessionState state) {
        if (!(state instanceof CallSessionState.Connected)) {
            throw new IllegalConversationStateException(
                    "Cannot transition to Greeting from state: " + state);
        }
    }

    void assertCanPromptPassengerDetails(CallSessionState state) {
        if (!(state instanceof CallSessionState.Greeting)
                && !(state instanceof CallSessionState.CollectingPassengerDetails)
                && !(state instanceof CallSessionState.AwaitingBookingConfirmation)) {
            throw new IllegalConversationStateException(
                    "Cannot transition to CollectingPassengerDetails from state: " + state);
        }
    }

    void assertCanAwaitBookingConfirmation(CallSessionState state) {
        if (!(state instanceof CallSessionState.CollectingPassengerDetails)) {
            throw new IllegalConversationStateException(
                    "Cannot transition to AwaitingBookingConfirmation from state: " + state);
        }
    }

    void assertCanConfirmBooking(CallSessionState state) {
        if (!(state instanceof CallSessionState.AwaitingBookingConfirmation)) {
            throw new IllegalConversationStateException(
                    "Cannot transition to DisruptionTriage from state: " + state);
        }
    }

    void assertCanPrepareHandoff(CallSessionState state) {
        if (!(state instanceof CallSessionState.DisruptionTriage)) {
            throw new IllegalConversationStateException(
                    "Cannot transition to HandoffReady from state: " + state);
        }
    }

    void assertCanTransferToOperator(CallSessionState state) {
        if (!(state instanceof CallSessionState.HandoffReady)) {
            throw new IllegalConversationStateException(
                    "Cannot transition to Transferred from state: " + state);
        }
    }
}
