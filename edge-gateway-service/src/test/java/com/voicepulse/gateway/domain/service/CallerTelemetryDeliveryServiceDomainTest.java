package com.voicepulse.gateway.domain.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.voicepulse.gateway.domain.model.CallSession;
import com.voicepulse.gateway.domain.model.DisconnectReason;
import com.voicepulse.gateway.domain.ports.outbound.CallerTelemetryDeliveryPort;
import com.voicepulse.gateway.domain.ports.outbound.SessionRegistryPort;
import com.voicepulse.shared.event.CallTelemetrySignal;
import com.voicepulse.shared.model.AudioChunk;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("CallerTelemetryDeliveryService Pure Domain Tests")
class CallerTelemetryDeliveryServiceDomainTest {

    private static final Instant T0 = Instant.parse("2026-12-06T16:57:00Z");

    @Mock private SessionRegistryPort sessionRegistry;

    @Mock private CallerTelemetryDeliveryPort callerTelemetryDeliveryPort;

    @InjectMocks private CallerTelemetryDeliveryService service;

    @Test
    @DisplayName("delivers telemetry when session is Connected, Streaming, or Bridged")
    void deliversTelemetryForActiveSessionStates() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        CallTelemetrySignal botSignal =
                CallTelemetrySignal.botTranscript(callId, 1L, T0, "Welcome to SkyWay.");

        CallSession connectedSession = CallSession.start(sessionId, T0);
        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.of(connectedSession));
        service.deliverTelemetry(botSignal);

        CallSession streamingSession = CallSession.start(sessionId, T0);
        streamingSession.acceptChunk(
                new AudioChunk(
                        sessionId,
                        0L,
                        T0.plusMillis(20),
                        new byte[640],
                        AudioFormat.PCM_16KHZ_MONO));
        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.of(streamingSession));
        service.deliverTelemetry(botSignal);

        CallSession bridgedSession = CallSession.start(sessionId, T0);
        bridgedSession.rerouteToOperator(
                "op-7", "/ws/operators/op-7/calls/" + sessionId + "/audio", T0.plusSeconds(1));
        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.of(bridgedSession));
        service.deliverTelemetry(botSignal);

        verify(callerTelemetryDeliveryPort, times(3)).deliverTelemetry(sessionId, botSignal);
    }

    @Test
    @DisplayName("silently suppresses telemetry when session is absent or Disconnected")
    void suppressesTelemetryForAbsentOrDisconnectedSessions() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        CallTelemetrySignal stateSignal =
                CallTelemetrySignal.callState(callId, 2L, T0, "DISRUPTION_TRIAGE");

        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.empty());
        service.deliverTelemetry(stateSignal);

        CallSession disconnectedSession = CallSession.start(sessionId, T0);
        disconnectedSession.terminate(DisconnectReason.CLIENT_HANGUP, T0.plusSeconds(5));
        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.of(disconnectedSession));
        service.deliverTelemetry(stateSignal);

        verifyNoInteractions(callerTelemetryDeliveryPort);
    }

    @Test
    @DisplayName("notifyHandoffConnected emits HANDOFF_CONNECTED signal for active session")
    void notifyHandoffConnectedEmitsSignal() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        CallSession bridgedSession = CallSession.start(sessionId, T0);
        bridgedSession.rerouteToOperator(
                "op-42", "/ws/operators/op-42/calls/" + sessionId + "/audio", T0.plusSeconds(1));
        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.of(bridgedSession));

        Instant connectedAt = T0.plusSeconds(2);
        service.notifyHandoffConnected(sessionId, "op-42", connectedAt);

        verify(callerTelemetryDeliveryPort)
                .deliverTelemetry(
                        sessionId,
                        CallTelemetrySignal.handoffConnected(callId, 0L, connectedAt, "op-42"));
    }

    @Test
    @DisplayName("rejects null dependencies and null arguments")
    void rejectsNullInputs() {
        assertThatThrownBy(() -> service.deliverTelemetry(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> service.notifyHandoffConnected(null, "op-1", Instant.now()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(
                        () ->
                                service.notifyHandoffConnected(
                                        CallSessionId.generate(), null, Instant.now()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(
                        () ->
                                service.notifyHandoffConnected(
                                        CallSessionId.generate(), "op-1", null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(
                        () -> new CallerTelemetryDeliveryService(null, callerTelemetryDeliveryPort))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new CallerTelemetryDeliveryService(sessionRegistry, null))
                .isInstanceOf(NullPointerException.class);
    }
}
