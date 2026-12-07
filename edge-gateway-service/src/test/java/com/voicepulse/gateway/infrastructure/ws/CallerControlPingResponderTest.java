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
import com.voicepulse.shared.infrastructure.kafka.serializer.KafkaJsonCodecProvider;
import com.voicepulse.shared.model.CallSessionId;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.PooledByteBufAllocator;
import java.nio.charset.StandardCharsets;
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
@DisplayName("CallerControlPingResponder Unit Tests")
class CallerControlPingResponderTest {

    private final NettyDataBufferFactory bufferFactory =
            new NettyDataBufferFactory(PooledByteBufAllocator.DEFAULT);

    @Mock private ConcurrentSessionRegistry sessionRegistry;

    private ObjectMapper objectMapper;
    private CallerControlPingResponder responder;

    @BeforeEach
    void setUp() {
        objectMapper = KafkaJsonCodecProvider.objectMapper();
        responder = new CallerControlPingResponder(sessionRegistry, objectMapper);
    }

    @Test
    @DisplayName("Valid PING JSON emits PONG text frame with callId and echoed timestamp")
    void validPing_emitsPongWithCallIdAndTimestamp() throws Exception {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession session = mockTextSession(true);
        when(sessionRegistry.emitMessage(eq(sessionId), any(WebSocketMessage.class)))
                .thenReturn(true);

        boolean handled =
                responder.tryHandlePing(sessionId, session, "{\"type\":\"PING\",\"ts\":1042.5}");

        assertThat(handled).isTrue();
        ArgumentCaptor<WebSocketMessage> messageCaptor =
                ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(sessionRegistry).emitMessage(eq(sessionId), messageCaptor.capture());

        WebSocketMessage emitted = messageCaptor.getValue();
        assertThat(emitted.getType()).isEqualTo(WebSocketMessage.Type.TEXT);
        JsonNode json = objectMapper.readTree(emitted.getPayloadAsText());
        assertThat(json.get("type").asText()).isEqualTo("PONG");
        assertThat(json.get("callId").asText()).isEqualTo(sessionId.toString());
        assertThat(json.get("ts").asDouble()).isEqualTo(1042.5);

        NettyBufferReleaser.release(emitted);
        assertThat(((NettyDataBuffer) emitted.getPayload()).getNativeBuffer().refCnt()).isZero();
    }

    @Test
    @DisplayName("Ignores non-PING JSON, blank text, and malformed JSON fail-open without throwing")
    void nonPingBlankAndMalformedJson_ignoredFailOpen() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession session = mock(WebSocketSession.class);

        assertThat(responder.tryHandlePing(sessionId, session, null)).isFalse();
        assertThat(responder.tryHandlePing(sessionId, session, "   ")).isFalse();
        assertThat(responder.tryHandlePing(sessionId, session, "not-json")).isFalse();
        assertThat(responder.tryHandlePing(sessionId, session, "{malformed")).isFalse();
        assertThat(responder.tryHandlePing(sessionId, session, "{\"type\":\"OTHER\",\"ts\":1.0}"))
                .isFalse();
        assertThat(responder.tryHandlePing(sessionId, session, "{\"ts\":1.0}")).isFalse();

        verify(sessionRegistry, never()).emitMessage(any(), any());
        verify(session, never()).textMessage(anyString());
    }

    @Test
    @DisplayName("Returns false without emitting when WebSocket session is closed")
    void closedSession_returnsFalseWithoutEmitting() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(false);

        boolean handled =
                responder.tryHandlePing(sessionId, session, "{\"type\":\"PING\",\"ts\":55.0}");

        assertThat(handled).isFalse();
        verify(session, never()).textMessage(anyString());
        verify(sessionRegistry, never()).emitMessage(any(), any());
    }

    @Test
    @DisplayName(
            "Deterministically releases Netty ByteBuf when emitMessage returns false or throws")
    void emitFailureOrException_releasesNettyByteBuf() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession session = mockTextSession(true);
        when(sessionRegistry.emitMessage(eq(sessionId), any(WebSocketMessage.class)))
                .thenReturn(false)
                .thenThrow(new IllegalStateException("sink terminated"));

        assertThat(responder.tryHandlePing(sessionId, session, "{\"type\":\"PING\",\"ts\":100.0}"))
                .isFalse();
        assertThat(responder.tryHandlePing(sessionId, session, "{\"type\":\"PING\",\"ts\":200.0}"))
                .isFalse();

        ArgumentCaptor<WebSocketMessage> messageCaptor =
                ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(sessionRegistry, times(2)).emitMessage(eq(sessionId), messageCaptor.capture());

        for (WebSocketMessage message : messageCaptor.getAllValues()) {
            NettyDataBuffer nettyBuffer = (NettyDataBuffer) message.getPayload();
            assertThat(nettyBuffer.getNativeBuffer().refCnt()).isZero();
        }
    }

    @Test
    @DisplayName("Fails open when ObjectMapper PONG serialization throws JsonProcessingException")
    void pongSerializationFailure_failsOpen() throws Exception {
        ObjectMapper mockMapper = mock(ObjectMapper.class);
        when(mockMapper.readValue("{\"type\":\"PING\",\"ts\":1.0}", CallerPingCommand.class))
                .thenReturn(new CallerPingCommand("PING", 1.0));
        when(mockMapper.writeValueAsString(any()))
                .thenThrow(new JsonProcessingException("serialization failure") {});

        CallerControlPingResponder failingResponder =
                new CallerControlPingResponder(sessionRegistry, mockMapper);
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);

        boolean handled =
                failingResponder.tryHandlePing(
                        sessionId, session, "{\"type\":\"PING\",\"ts\":1.0}");

        assertThat(handled).isFalse();
        verify(session, never()).textMessage(anyString());
        verify(sessionRegistry, never()).emitMessage(any(), any());
    }

    @Test
    @DisplayName("Rejects null sessionId or WebSocketSession")
    void nullArguments_throwNullPointerException() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession session = mock(WebSocketSession.class);

        assertThatThrownBy(() -> responder.tryHandlePing(null, session, "{}"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> responder.tryHandlePing(sessionId, null, "{}"))
                .isInstanceOf(NullPointerException.class);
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
