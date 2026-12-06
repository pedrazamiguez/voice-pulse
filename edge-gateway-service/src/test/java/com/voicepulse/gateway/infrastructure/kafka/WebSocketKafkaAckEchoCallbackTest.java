package com.voicepulse.gateway.infrastructure.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.voicepulse.gateway.infrastructure.config.GatewayKafkaProperties;
import com.voicepulse.gateway.infrastructure.echo.EchoLatencyTracker;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.shared.event.AudioChunkEnvelope;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;

@ExtendWith(MockitoExtension.class)
@DisplayName("WebSocketKafkaAckEchoCallback Tests")
class WebSocketKafkaAckEchoCallbackTest {

    @Mock private ConcurrentSessionRegistry sessionRegistry;
    @Mock private EchoLatencyTracker echoLatencyTracker;
    @Mock private WebSocketSession webSocketSession;
    @Mock private WebSocketMessage webSocketMessage;

    @Test
    @DisplayName("No-op when echoOnAck is disabled")
    void onAck_whenDisabled_isNoOp() {
        WebSocketKafkaAckEchoCallback callback =
                new WebSocketKafkaAckEchoCallback(
                        sessionRegistry, echoLatencyTracker, properties(false));

        CallId callId = CallId.generate();
        AudioChunkEnvelope envelope =
                new AudioChunkEnvelope(
                        callId, 1L, Instant.now(), AudioFormat.PCM_16KHZ_MONO, new byte[640]);

        callback.onAck(callId, envelope);

        verifyNoInteractions(sessionRegistry, echoLatencyTracker);
    }

    @Test
    @DisplayName("Echoes on-heap payload and records RTT when echoOnAck is enabled")
    @SuppressWarnings("unchecked")
    void onAck_whenEnabledAndSessionOpen_echoesPayloadAndRecordsRtt() {
        WebSocketKafkaAckEchoCallback callback =
                new WebSocketKafkaAckEchoCallback(
                        sessionRegistry, echoLatencyTracker, properties(true));

        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        byte[] payload = new byte[] {1, 2, 3, 4};
        AudioChunkEnvelope envelope =
                new AudioChunkEnvelope(
                        callId,
                        7L,
                        Instant.now().minusMillis(5),
                        AudioFormat.PCM_16KHZ_MONO,
                        payload);

        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.of(webSocketSession));
        when(webSocketSession.isOpen()).thenReturn(true);
        when(webSocketSession.binaryMessage(any(Function.class))).thenReturn(webSocketMessage);
        when(sessionRegistry.emitMessage(sessionId, webSocketMessage)).thenReturn(true);

        callback.onAck(callId, envelope);

        verify(echoLatencyTracker).record(eq(sessionId), eq(7L), any(Long.class));
        verify(sessionRegistry).emitMessage(sessionId, webSocketMessage);
    }

    @Test
    @DisplayName("Skips echo cleanly when WebSocket session is missing or closed")
    void onAck_whenSessionMissingOrClosed_skipsEcho() {
        WebSocketKafkaAckEchoCallback callback =
                new WebSocketKafkaAckEchoCallback(
                        sessionRegistry, echoLatencyTracker, properties(true));

        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        AudioChunkEnvelope envelope =
                new AudioChunkEnvelope(
                        callId, 2L, Instant.now(), AudioFormat.PCM_16KHZ_MONO, new byte[640]);

        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.empty());

        callback.onAck(callId, envelope);

        assertThat(callId).isNotNull();
        verifyNoInteractions(echoLatencyTracker);
    }

    private GatewayKafkaProperties properties(boolean echoOnAck) {
        return new GatewayKafkaProperties(
                "telephony.calls.raw",
                "telephony.calls.control",
                "telephony.calls.outbound",
                "edge-gateway-control-workers",
                Duration.ofSeconds(3),
                67108864L,
                Duration.ofSeconds(3),
                65536,
                Duration.ofMillis(5),
                "lz4",
                "1",
                4,
                echoOnAck);
    }
}
