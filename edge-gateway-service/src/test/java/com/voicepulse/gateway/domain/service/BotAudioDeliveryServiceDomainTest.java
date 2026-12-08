package com.voicepulse.gateway.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.instancio.Select.field;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.voicepulse.gateway.domain.model.BotAudioDeliveryOutcome;
import com.voicepulse.gateway.domain.model.CallSession;
import com.voicepulse.gateway.domain.model.DisconnectReason;
import com.voicepulse.gateway.domain.ports.outbound.BotAudioDeliveryPort;
import com.voicepulse.gateway.domain.ports.outbound.SessionRegistryPort;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import com.voicepulse.shared.model.AudioChunk;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Instant;
import java.util.Optional;
import org.instancio.Instancio;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("BotAudioDeliveryService Pure Domain Tests")
class BotAudioDeliveryServiceDomainTest {

    @Mock private SessionRegistryPort sessionRegistry;

    @Mock private BotAudioDeliveryPort botAudioDeliveryPort;

    @InjectMocks private BotAudioDeliveryService service;

    @Test
    @DisplayName("delivers non-empty PCM frame when session is Connected")
    void deliversAudioWhenSessionConnected() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        CallSession session = CallSession.start(sessionId, Instant.now());
        byte[] pcmData = new byte[640];
        OutboundAudioChunkEnvelope envelope = createEnvelope(callId, 1L, 0L, pcmData, false);

        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.of(session));
        when(botAudioDeliveryPort.deliverAudioFrame(sessionId, pcmData)).thenReturn(true);

        BotAudioDeliveryOutcome outcome = service.deliverBotAudio(envelope);

        assertThat(outcome)
                .isEqualTo(new BotAudioDeliveryOutcome.Delivered(sessionId, 1L, 0L, 640));
        verify(botAudioDeliveryPort).deliverAudioFrame(sessionId, pcmData);
    }

    @Test
    @DisplayName("delivers non-empty PCM frame when session is Streaming")
    void deliversAudioWhenSessionStreaming() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        Instant t0 = Instant.now().minusSeconds(2);
        CallSession session = CallSession.start(sessionId, t0);
        session.acceptChunk(
                new AudioChunk(
                        sessionId,
                        0L,
                        t0.plusMillis(20),
                        new byte[640],
                        AudioFormat.PCM_16KHZ_MONO));

        byte[] pcmData = new byte[320];
        OutboundAudioChunkEnvelope envelope = createEnvelope(callId, 2L, 3L, pcmData, true);

        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.of(session));
        when(botAudioDeliveryPort.deliverAudioFrame(sessionId, pcmData)).thenReturn(true);

        BotAudioDeliveryOutcome outcome = service.deliverBotAudio(envelope);

        assertThat(outcome)
                .isEqualTo(new BotAudioDeliveryOutcome.Delivered(sessionId, 2L, 3L, 320));
        verify(botAudioDeliveryPort).deliverAudioFrame(sessionId, pcmData);
    }

    @Test
    @DisplayName("returns TransportUnavailable when active session transport rejects frame")
    void returnsTransportUnavailableWhenPortReturnsFalse() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        CallSession session = CallSession.start(sessionId, Instant.now());
        byte[] pcmData = new byte[640];
        OutboundAudioChunkEnvelope envelope = createEnvelope(callId, 1L, 1L, pcmData, false);

        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.of(session));
        when(botAudioDeliveryPort.deliverAudioFrame(sessionId, pcmData)).thenReturn(false);

        BotAudioDeliveryOutcome outcome = service.deliverBotAudio(envelope);

        assertThat(outcome).isEqualTo(new BotAudioDeliveryOutcome.TransportUnavailable(sessionId));
    }

    @Test
    @DisplayName("preempts bot audio with PreemptedByBridge when session is Bridged")
    void preemptsBotAudioWhenSessionBridged() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        Instant t0 = Instant.now().minusSeconds(3);
        CallSession session = CallSession.start(sessionId, t0);
        session.rerouteToOperator(
                "op-42", "/ws/operators/op-42/calls/" + sessionId + "/audio", t0.plusSeconds(1));
        OutboundAudioChunkEnvelope envelope = createEnvelope(callId, 1L, 4L, new byte[640], false);

        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.of(session));

        BotAudioDeliveryOutcome outcome = service.deliverBotAudio(envelope);

        assertThat(outcome)
                .isEqualTo(new BotAudioDeliveryOutcome.PreemptedByBridge(sessionId, "op-42"));
        verifyNoInteractions(botAudioDeliveryPort);
    }

    @Test
    @DisplayName("ignores bot audio with SessionTerminated when session is Disconnected")
    void ignoresBotAudioWhenSessionDisconnected() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        Instant t0 = Instant.now().minusSeconds(5);
        CallSession session = CallSession.start(sessionId, t0);
        session.terminate(DisconnectReason.CLIENT_HANGUP, t0.plusSeconds(2));
        OutboundAudioChunkEnvelope envelope = createEnvelope(callId, 1L, 5L, new byte[640], false);

        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.of(session));

        BotAudioDeliveryOutcome outcome = service.deliverBotAudio(envelope);

        assertThat(outcome).isEqualTo(new BotAudioDeliveryOutcome.SessionTerminated(sessionId));
        verifyNoInteractions(botAudioDeliveryPort);
    }

    @Test
    @DisplayName("returns SessionNotFound when call session does not exist")
    void returnsSessionNotFoundWhenMissing() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        OutboundAudioChunkEnvelope envelope = createEnvelope(callId, 1L, 0L, new byte[640], false);

        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.empty());

        BotAudioDeliveryOutcome outcome = service.deliverBotAudio(envelope);

        assertThat(outcome).isEqualTo(new BotAudioDeliveryOutcome.SessionNotFound(sessionId));
        verifyNoInteractions(botAudioDeliveryPort);
    }

    @Test
    @DisplayName("ignores zero-byte isFinalChunk sentinel without invoking BotAudioDeliveryPort")
    void ignoresEmptyFinalSentinelWithZeroPortInvocations() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        CallSession session = CallSession.start(sessionId, Instant.now());
        OutboundAudioChunkEnvelope sentinel = createEnvelope(callId, 7L, 12L, new byte[0], true);

        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.of(session));

        BotAudioDeliveryOutcome outcome = service.deliverBotAudio(sentinel);

        assertThat(outcome)
                .isEqualTo(new BotAudioDeliveryOutcome.EmptySentinelIgnored(sessionId, 7L, 12L));
        verifyNoInteractions(botAudioDeliveryPort);
    }

    @Test
    @DisplayName("rejects null envelope and null constructor dependencies")
    void validatesNullArguments() {
        assertThatThrownBy(() -> service.deliverBotAudio(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("envelope cannot be null");

        assertThatThrownBy(() -> new BotAudioDeliveryService(null, botAudioDeliveryPort))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("sessionRegistry cannot be null");

        assertThatThrownBy(() -> new BotAudioDeliveryService(sessionRegistry, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("botAudioDeliveryPort cannot be null");
    }

    @Test
    @DisplayName(
            "delivers closing HandoffReady turn frames while Bridged through isFinalChunk and"
                    + " preempts subsequent or stale turnIds")
    void deliversClosingHandoffAudioWhileBridgedAndPreemptsStaleTurns() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        Instant t0 = Instant.now().minusSeconds(4);
        CallSession session = CallSession.start(sessionId, t0);

        // Prior turn 1 delivered before HANDOFF_READY
        OutboundAudioChunkEnvelope priorChunk = createEnvelope(callId, 1L, 0L, new byte[640], true);
        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.of(session));
        when(botAudioDeliveryPort.deliverAudioFrame(sessionId, priorChunk.pcmData()))
                .thenReturn(true);
        assertThat(service.deliverBotAudio(priorChunk))
                .isInstanceOf(BotAudioDeliveryOutcome.Delivered.class);

        // HANDOFF_READY then immediate Bridged transition
        session.markHandoffReady(Instant.now());
        session.rerouteToOperator(
                "op-42",
                "/ws/operators/op-42/calls/" + sessionId + "/audio",
                Instant.now().plusMillis(50));

        // Stale turn 1 is preempted while Bridged
        OutboundAudioChunkEnvelope staleTurn1 =
                createEnvelope(callId, 1L, 1L, new byte[640], false);
        assertThat(service.deliverBotAudio(staleTurn1))
                .isEqualTo(new BotAudioDeliveryOutcome.PreemptedByBridge(sessionId, "op-42"));

        // Closing turn 2 chunks 0..2 deliver cleanly while Bridged
        byte[] chunk0Pcm = new byte[640];
        chunk0Pcm[0] = 11;
        OutboundAudioChunkEnvelope closing0 = createEnvelope(callId, 2L, 0L, chunk0Pcm, false);
        when(botAudioDeliveryPort.deliverAudioFrame(sessionId, closing0.pcmData()))
                .thenReturn(true);
        assertThat(service.deliverBotAudio(closing0))
                .isEqualTo(new BotAudioDeliveryOutcome.Delivered(sessionId, 2L, 0L, 640));

        byte[] chunk1Pcm = new byte[640];
        chunk1Pcm[0] = 22;
        OutboundAudioChunkEnvelope closing1 = createEnvelope(callId, 2L, 1L, chunk1Pcm, true);
        when(botAudioDeliveryPort.deliverAudioFrame(sessionId, closing1.pcmData()))
                .thenReturn(true);
        assertThat(service.deliverBotAudio(closing1))
                .isEqualTo(new BotAudioDeliveryOutcome.Delivered(sessionId, 2L, 1L, 640));

        // Subsequent or stale turns after final closing chunk are preempted
        OutboundAudioChunkEnvelope staleTurn99 =
                createEnvelope(callId, 99L, 0L, new byte[640], false);
        assertThat(service.deliverBotAudio(staleTurn99))
                .isEqualTo(new BotAudioDeliveryOutcome.PreemptedByBridge(sessionId, "op-42"));
    }

    private static OutboundAudioChunkEnvelope createEnvelope(
            CallId callId, long turnId, long seq, byte[] pcmData, boolean isFinalChunk) {
        return Instancio.of(OutboundAudioChunkEnvelope.class)
                .set(field(OutboundAudioChunkEnvelope::callId), callId)
                .set(field(OutboundAudioChunkEnvelope::turnId), turnId)
                .set(field(OutboundAudioChunkEnvelope::sequenceNumber), seq)
                .set(field(OutboundAudioChunkEnvelope::pcmData), pcmData)
                .set(field(OutboundAudioChunkEnvelope::isFinalChunk), isFinalChunk)
                .create();
    }
}
