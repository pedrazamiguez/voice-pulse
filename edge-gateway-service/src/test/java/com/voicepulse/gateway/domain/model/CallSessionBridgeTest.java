package com.voicepulse.gateway.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.gateway.domain.exception.IllegalSessionStateException;
import com.voicepulse.shared.model.AudioChunk;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("CallSession Bridged State & BridgeAuthorizationStatus Tests")
class CallSessionBridgeTest {

    @Test
    @DisplayName(
            "rerouteToOperator transitions active session to Bridged and is idempotent for same"
                    + " assignment")
    void shouldTransitionToBridgedAndBeIdempotent() {
        CallSessionId sessionId = CallSessionId.generate();
        Instant createdAt = Instant.now().minusSeconds(10);
        CallSession session = CallSession.start(sessionId, createdAt);
        Instant bridgedAt = Instant.now();
        String endpoint = "/ws/operators/op-42/calls/" + sessionId + "/audio";

        session.rerouteToOperator("op-42", endpoint, bridgedAt);

        assertThat(session.isBridged()).isTrue();
        assertThat(session.bridgedOperatorId()).contains("op-42");
        assertThat(session.state())
                .isEqualTo(new CallSessionState.Bridged("op-42", endpoint, bridgedAt));

        session.rerouteToOperator("op-42", endpoint, bridgedAt.plusSeconds(1));
        assertThat(session.state())
                .isEqualTo(new CallSessionState.Bridged("op-42", endpoint, bridgedAt));
    }

    @Test
    @DisplayName("acceptChunk preserves Bridged state while updating sequence number and timestamp")
    void shouldPreserveBridgedStateOnAudioChunk() {
        CallSessionId sessionId = CallSessionId.generate();
        Instant t0 = Instant.now().minusSeconds(5);
        CallSession session = CallSession.start(sessionId, t0);
        session.acceptChunk(
                new AudioChunk(
                        sessionId,
                        0L,
                        t0.plusMillis(20),
                        new byte[640],
                        AudioFormat.PCM_16KHZ_MONO));
        Instant bridgedAt = t0.plusSeconds(1);
        String endpoint = "/ws/operators/op-7/calls/" + sessionId + "/audio";
        session.rerouteToOperator("op-7", endpoint, bridgedAt);

        Instant chunkTs = bridgedAt.plusMillis(40);
        session.acceptChunk(
                new AudioChunk(sessionId, 1L, chunkTs, new byte[640], AudioFormat.PCM_16KHZ_MONO));

        assertThat(session.isBridged()).isTrue();
        assertThat(session.state())
                .isEqualTo(new CallSessionState.Bridged("op-7", endpoint, bridgedAt));
        assertThat(session.lastSequenceNumber()).isEqualTo(1L);
        assertThat(session.lastActivityAt()).isEqualTo(chunkTs);
    }

    @Test
    @DisplayName("rerouteToOperator rejects conflicting operator assignment or terminated session")
    void shouldRejectConflictingOperatorOrTerminatedSession() {
        CallSessionId sessionId = CallSessionId.generate();
        CallSession session = CallSession.start(sessionId, Instant.now().minusSeconds(5));
        session.rerouteToOperator(
                "op-1", "/ws/operators/op-1/calls/" + sessionId + "/audio", Instant.now());

        assertThatThrownBy(
                        () ->
                                session.rerouteToOperator(
                                        "op-2",
                                        "/ws/operators/op-2/calls/" + sessionId + "/audio",
                                        Instant.now()))
                .isInstanceOf(IllegalSessionStateException.class);

        CallSession closed =
                CallSession.start(CallSessionId.generate(), Instant.now().minusSeconds(5));
        closed.terminate(DisconnectReason.CLIENT_HANGUP, Instant.now());
        assertThatThrownBy(
                        () ->
                                closed.rerouteToOperator(
                                        "op-1",
                                        "/ws/operators/op-1/calls/" + closed.id() + "/audio",
                                        Instant.now()))
                .isInstanceOf(IllegalSessionStateException.class);
    }

    @Test
    @DisplayName("CallSessionState.Bridged and BridgeAuthorizationStatus validate non-blank fields")
    void shouldValidateValueObjects() {
        CallSessionId sessionId = CallSessionId.generate();
        assertThatThrownBy(() -> new CallSessionState.Bridged(" ", "/ws/path", Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CallSessionState.Bridged("op-1", " ", Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BridgeAuthorizationStatus.Authorized(sessionId, " "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                new BridgeAuthorizationStatus.UnauthorizedOperator(
                                        sessionId, " ", "op-1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                new BridgeAuthorizationStatus.UnauthorizedOperator(
                                        sessionId, "op-2", " "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "markHandoffReady tracks closing turn progression from AwaitingClosingAudio to"
                    + " StreamingClosingAudio to Completed even while Bridged")
    void shouldProgressClosingHandoffTurnStateAcrossBridge() {
        CallSessionId sessionId = CallSessionId.generate();
        Instant t0 = Instant.parse("2026-12-08T10:00:00Z");
        CallSession session = CallSession.start(sessionId, t0);

        // Observe turn 1 (non-closing) and turn 2 (interrupted pre-barge-in without final chunk)
        assertThat(session.canDeliverBotAudio(1L, true, true, t0.plusSeconds(1))).isTrue();
        assertThat(session.canDeliverBotAudio(2L, false, true, t0.plusSeconds(2))).isTrue();
        assertThat(session.highestObservedBotTurnId()).isEqualTo(2L);
        assertThat(session.lastClosedBotTurnId()).isEqualTo(1L);

        // HANDOFF_READY sets AwaitingClosingAudio(minExclusiveTurnId = 2L)
        Instant handoffAt = t0.plusSeconds(3);
        session.markHandoffReady(handoffAt);
        assertThat(session.closingHandoffTurnState())
                .isInstanceOf(ClosingHandoffTurnState.AwaitingClosingAudio.class);
        assertThat(
                        ((ClosingHandoffTurnState.AwaitingClosingAudio)
                                        session.closingHandoffTurnState())
                                .minExclusiveTurnId())
                .isEqualTo(2L);
        assertThat(session.shouldPreserveClosingBotAudioOnBridge(handoffAt.plusMillis(100)))
                .isTrue();

        // Early OperatorRerouteSignal bridges the session before closing TTS chunks arrive
        session.rerouteToOperator(
                "op-42",
                "/ws/operators/op-42/calls/" + sessionId + "/audio",
                handoffAt.plusMillis(200));

        // Pre-barge-in / stale turns <= 2L are rejected while Bridged
        assertThat(session.canDeliverBotAudio(1L, false, true, handoffAt.plusMillis(300)))
                .isFalse();
        assertThat(session.canDeliverBotAudio(2L, false, true, handoffAt.plusMillis(300)))
                .isFalse();

        // Turn 3 (closing HandoffReady turn) progresses Awaiting -> Streaming -> Completed
        assertThat(session.canDeliverBotAudio(3L, false, true, handoffAt.plusMillis(400))).isTrue();
        assertThat(session.closingHandoffTurnState())
                .isInstanceOf(ClosingHandoffTurnState.StreamingClosingAudio.class);
        assertThat(session.canDeliverBotAudio(99L, false, true, handoffAt.plusMillis(450)))
                .isFalse();
        assertThat(session.canDeliverBotAudio(3L, false, true, handoffAt.plusMillis(500))).isTrue();
        assertThat(session.canDeliverBotAudio(3L, true, true, handoffAt.plusMillis(600))).isTrue();
        assertThat(session.closingHandoffTurnState())
                .isEqualTo(new ClosingHandoffTurnState.Completed());

        // Preservation stays true for just-delivered closing audio so Web Audio isn't flushed
        assertThat(session.shouldPreserveClosingBotAudioOnBridge(handoffAt.plusMillis(700)))
                .isTrue();
        // Subsequent/stale turns after Completed are rejected while Bridged
        assertThat(session.canDeliverBotAudio(3L, false, true, handoffAt.plusMillis(800)))
                .isFalse();
        assertThat(session.canDeliverBotAudio(4L, false, true, handoffAt.plusMillis(800)))
                .isFalse();
    }

    @Test
    @DisplayName(
            "closing handoff allowance expires fail-open after deadline, on barge-in, and on"
                    + " operator speech")
    void shouldExpireCancelAndCutOffClosingHandoffAllowance() {
        Instant t0 = Instant.parse("2026-12-08T10:00:00Z");

        // 1. Fail-open deadline expiry
        CallSessionId expiredId = CallSessionId.generate();
        CallSession expired = CallSession.start(expiredId, t0);
        expired.markHandoffReady(t0.plusSeconds(1));
        expired.rerouteToOperator(
                "op-1", "/ws/operators/op-1/calls/" + expiredId + "/audio", t0.plusSeconds(2));
        Instant pastDeadline = t0.plusSeconds(40);
        assertThat(expired.shouldPreserveClosingBotAudioOnBridge(pastDeadline)).isFalse();
        assertThat(expired.canDeliverBotAudio(1L, false, true, pastDeadline)).isFalse();
        assertThat(expired.closingHandoffTurnState())
                .isEqualTo(new ClosingHandoffTurnState.Completed());

        // 2. Caller barge-in cancellation
        CallSessionId bargedId = CallSessionId.generate();
        CallSession barged = CallSession.start(bargedId, t0);
        barged.markHandoffReady(t0.plusSeconds(1));
        barged.rerouteToOperator(
                "op-2", "/ws/operators/op-2/calls/" + bargedId + "/audio", t0.plusSeconds(2));
        assertThat(barged.canDeliverBotAudio(1L, false, true, t0.plusSeconds(3))).isTrue();
        assertThat(barged.cancelClosingHandoffOnBargeIn()).isTrue();
        assertThat(barged.cancelClosingHandoffOnBargeIn()).isFalse();
        assertThat(barged.shouldPreserveClosingBotAudioOnBridge(t0.plusSeconds(4))).isFalse();
        assertThat(barged.canDeliverBotAudio(1L, false, true, t0.plusSeconds(4))).isFalse();

        // 3. Operator speech cutoff
        CallSessionId operatorSpokeId = CallSessionId.generate();
        CallSession operatorSpoke = CallSession.start(operatorSpokeId, t0);
        operatorSpoke.markHandoffReady(t0.plusSeconds(1));
        operatorSpoke.rerouteToOperator(
                "op-3",
                "/ws/operators/op-3/calls/" + operatorSpokeId + "/audio",
                t0.plusSeconds(2));
        assertThat(operatorSpoke.canDeliverBotAudio(1L, false, true, t0.plusSeconds(3))).isTrue();
        assertThat(operatorSpoke.completeClosingHandoffAudioOnOperatorSpeech()).isTrue();
        assertThat(operatorSpoke.completeClosingHandoffAudioOnOperatorSpeech()).isFalse();
        assertThat(operatorSpoke.canDeliverBotAudio(1L, false, true, t0.plusSeconds(4))).isFalse();
        assertThat(operatorSpoke.shouldPreserveClosingBotAudioOnBridge(t0.plusSeconds(4)))
                .isFalse();
    }
}
