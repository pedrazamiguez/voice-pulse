package com.voicepulse.gateway.infrastructure.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.shared.event.CallTelemetrySignal;
import com.voicepulse.shared.infrastructure.kafka.serializer.KafkaJsonCodecProvider;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.CallSessionId;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.PooledByteBufAllocator;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.buffer.NettyDataBuffer;
import org.springframework.core.io.buffer.NettyDataBufferFactory;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;

@ExtendWith(MockitoExtension.class)
@DisplayName("WebSocketCallerTelemetryAdapter Unit Tests")
class WebSocketCallerTelemetryAdapterTest {

    private static final Instant T0 = Instant.parse("2026-12-06T16:57:05Z");

    private final NettyDataBufferFactory bufferFactory =
            new NettyDataBufferFactory(PooledByteBufAllocator.DEFAULT);

    @Mock private ConcurrentSessionRegistry sessionRegistry;

    private ObjectMapper objectMapper;
    private WebSocketCallerTelemetryAdapter adapter;

    @BeforeEach
    void setUp() {
        objectMapper = KafkaJsonCodecProvider.objectMapper();
        adapter = new WebSocketCallerTelemetryAdapter(sessionRegistry, objectMapper);
    }

    @Test
    @DisplayName("serializes CallTelemetrySignal with ObjectMapper and emits text WebSocket frame")
    void serializesAndEmitsTextFrameToOpenSession() throws Exception {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        WebSocketSession callerWs = mockTextSession(true);
        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.of(callerWs));
        when(sessionRegistry.emitMessage(eq(sessionId), any(WebSocketMessage.class)))
                .thenReturn(true);

        CallTelemetrySignal signal =
                CallTelemetrySignal.botTranscript(
                        callId, 1L, T0, "I see your flight SW-104 was cancelled.");

        boolean delivered = adapter.deliverTelemetry(sessionId, signal);

        assertThat(delivered).isTrue();
        ArgumentCaptor<WebSocketMessage> messageCaptor =
                ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(sessionRegistry).emitMessage(eq(sessionId), messageCaptor.capture());

        WebSocketMessage emitted = messageCaptor.getValue();
        assertThat(emitted.getType()).isEqualTo(WebSocketMessage.Type.TEXT);
        JsonNode json = objectMapper.readTree(emitted.getPayloadAsText());
        assertThat(json.get("type").asText()).isEqualTo("BOT_TRANSCRIPT");
        assertThat(json.get("callId").asText()).isEqualTo(callId.toString());
        assertThat(json.get("speaker").asText()).isEqualTo("BOT");
        assertThat(json.get("text").asText()).isEqualTo("I see your flight SW-104 was cancelled.");
        assertThat(json.get("timestamp").asText()).isEqualTo(T0.toString());

        NettyBufferReleaser.release(emitted);
        assertThat(((NettyDataBuffer) emitted.getPayload()).getNativeBuffer().refCnt()).isZero();
    }

    @Test
    @DisplayName("returns false without emitting when session is absent or closed")
    void returnsFalseWhenSessionAbsentOrClosed() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        CallTelemetrySignal signal = CallTelemetrySignal.callState(callId, 0L, T0, "GREETING");

        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.empty());
        assertThat(adapter.deliverTelemetry(sessionId, signal)).isFalse();

        WebSocketSession closedWs = mock(WebSocketSession.class);
        when(closedWs.isOpen()).thenReturn(false);
        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.of(closedWs));
        assertThat(adapter.deliverTelemetry(sessionId, signal)).isFalse();

        verify(sessionRegistry, never()).emitMessage(any(), any());
    }

    @Test
    @DisplayName("releases Netty buffer deterministically when emitMessage fails or throws")
    void releasesNettyBufferOnEmitFailureOrException() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        WebSocketSession callerWs = mockTextSession(true);
        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.of(callerWs));
        when(sessionRegistry.emitMessage(eq(sessionId), any(WebSocketMessage.class)))
                .thenReturn(false)
                .thenThrow(new IllegalStateException("sink terminated"));

        CallTelemetrySignal signal =
                CallTelemetrySignal.userTranscript(callId, 2L, T0, "Alpha 8 Foxtrot 9 Xray 2");

        assertThat(adapter.deliverTelemetry(sessionId, signal)).isFalse();
        assertThat(adapter.deliverTelemetry(sessionId, signal)).isFalse();

        ArgumentCaptor<WebSocketMessage> messageCaptor =
                ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(sessionRegistry, times(2)).emitMessage(eq(sessionId), messageCaptor.capture());

        for (WebSocketMessage message : messageCaptor.getAllValues()) {
            NettyDataBuffer nettyBuffer = (NettyDataBuffer) message.getPayload();
            assertThat(nettyBuffer.getNativeBuffer().refCnt()).isZero();
        }
    }

    @Test
    @DisplayName("fails open when ObjectMapper serialization fails")
    void failsOpenOnSerializationError() throws Exception {
        ObjectMapper failingMapper = mock(ObjectMapper.class);
        when(failingMapper.writeValueAsString(any()))
                .thenThrow(new JsonProcessingException("serialization error") {});
        WebSocketCallerTelemetryAdapter failingAdapter =
                new WebSocketCallerTelemetryAdapter(sessionRegistry, failingMapper);

        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        WebSocketSession callerWs = mock(WebSocketSession.class);
        when(callerWs.isOpen()).thenReturn(true);
        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.of(callerWs));

        boolean result =
                failingAdapter.deliverTelemetry(
                        sessionId, CallTelemetrySignal.callState(callId, 1L, T0, "GREETING"));

        assertThat(result).isFalse();
        verify(callerWs, never()).textMessage(anyString());
        verify(sessionRegistry, never()).emitMessage(any(), any());
    }

    @Test
    @DisplayName("rejects null parameters")
    void rejectsNullParameters() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        CallTelemetrySignal signal = CallTelemetrySignal.callState(callId, 0L, T0, "GREETING");

        assertThatThrownBy(() -> adapter.deliverTelemetry(null, signal))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> adapter.deliverTelemetry(sessionId, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "routes HANDOFF_COMPLETED through emitFinalMessageAndComplete and releases buffer on"
                    + " failure")
    void routesHandoffCompletedThroughEmitFinalAndReleasesOnFailure() throws Exception {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        WebSocketSession callerWs = mockTextSession(true);
        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.of(callerWs));
        when(sessionRegistry.emitFinalMessageAndComplete(
                        eq(sessionId), any(WebSocketMessage.class)))
                .thenReturn(true)
                .thenReturn(false);

        CallTelemetrySignal signal =
                CallTelemetrySignal.handoffCompleted(
                        callId, 11L, T0, "op-alex-1", "Rebooked on SW-210");

        assertThat(adapter.deliverTelemetry(sessionId, signal)).isTrue();
        assertThat(adapter.deliverTelemetry(sessionId, signal)).isFalse();

        ArgumentCaptor<WebSocketMessage> messageCaptor =
                ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(sessionRegistry, times(2))
                .emitFinalMessageAndComplete(eq(sessionId), messageCaptor.capture());
        verify(sessionRegistry, never()).emitMessage(any(), any());

        WebSocketMessage first = messageCaptor.getAllValues().get(0);
        JsonNode json = objectMapper.readTree(first.getPayloadAsText());
        assertThat(json.get("type").asText()).isEqualTo("HANDOFF_COMPLETED");
        assertThat(json.get("state").asText()).isEqualTo("COMPLETED");
        assertThat(json.get("speaker").asText()).isEqualTo("op-alex-1");
        assertThat(json.get("text").asText()).isEqualTo("Rebooked on SW-210");
        NettyBufferReleaser.release(first);
        assertThat(((NettyDataBuffer) first.getPayload()).getNativeBuffer().refCnt()).isZero();

        WebSocketMessage second = messageCaptor.getAllValues().get(1);
        assertThat(((NettyDataBuffer) second.getPayload()).getNativeBuffer().refCnt()).isZero();
    }

    private WebSocketSession mockTextSession(boolean open) {
        WebSocketSession ws = mock(WebSocketSession.class);
        when(ws.isOpen()).thenReturn(open);
        when(ws.textMessage(anyString()))
                .thenAnswer(
                        inv -> {
                            String text = inv.getArgument(0);
                            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
                            ByteBuf nativeBuf =
                                    PooledByteBufAllocator.DEFAULT.directBuffer(bytes.length);
                            nativeBuf.writeBytes(bytes);
                            return new WebSocketMessage(
                                    WebSocketMessage.Type.TEXT, bufferFactory.wrap(nativeBuf));
                        });
        return ws;
    }
}
