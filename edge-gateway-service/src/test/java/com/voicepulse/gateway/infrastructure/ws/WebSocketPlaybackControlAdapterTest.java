package com.voicepulse.gateway.infrastructure.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.shared.model.CallSessionId;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.PooledByteBufAllocator;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.NettyDataBuffer;
import org.springframework.core.io.buffer.NettyDataBufferFactory;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

@ExtendWith(MockitoExtension.class)
@DisplayName("WebSocketPlaybackControlAdapter Unit Tests")
class WebSocketPlaybackControlAdapterTest {

    @Mock private ConcurrentSessionRegistry sessionRegistry;

    @Mock private WebSocketSession webSocketSession;

    @Mock private WebSocketMessage textMessage;

    @InjectMocks private WebSocketPlaybackControlAdapter adapter;

    @Captor private ArgumentCaptor<String> payloadCaptor;

    @Test
    @DisplayName("interruptPlayback purges outbound buffer and emits OP_INTERRUPT text message")
    void interruptPlaybackPurgesAndEmitsInterrupt() {
        CallSessionId sessionId = CallSessionId.generate();
        when(sessionRegistry.purgeOutboundBuffer(sessionId)).thenReturn(3);
        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.of(webSocketSession));
        when(webSocketSession.isOpen()).thenReturn(true);
        when(webSocketSession.textMessage(payloadCaptor.capture())).thenReturn(textMessage);
        when(sessionRegistry.emitMessage(sessionId, textMessage)).thenReturn(true);

        adapter.interruptPlayback(sessionId);

        verify(sessionRegistry).purgeOutboundBuffer(sessionId);
        verify(webSocketSession).textMessage(any());
        verify(sessionRegistry).emitMessage(eq(sessionId), eq(textMessage));

        assertThat(payloadCaptor.getValue())
                .contains("\"op\":\"INTERRUPT\"")
                .contains("\"callId\":\"" + sessionId.value() + "\"");
    }

    @Test
    @DisplayName(
            "interruptPlayback purges buffer and exits gracefully when WebSocket session is absent")
    void interruptPlaybackWhenSessionAbsent() {
        CallSessionId sessionId = CallSessionId.generate();
        when(sessionRegistry.purgeOutboundBuffer(sessionId)).thenReturn(0);
        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.empty());

        adapter.interruptPlayback(sessionId);

        verify(sessionRegistry).purgeOutboundBuffer(sessionId);
        verify(sessionRegistry, never()).emitMessage(any(), any());
    }

    @Test
    @DisplayName(
            "interruptPlayback purges buffer and exits gracefully when WebSocket session is closed")
    void interruptPlaybackWhenSessionClosed() {
        CallSessionId sessionId = CallSessionId.generate();
        when(sessionRegistry.purgeOutboundBuffer(sessionId)).thenReturn(1);
        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.of(webSocketSession));
        when(webSocketSession.isOpen()).thenReturn(false);

        adapter.interruptPlayback(sessionId);

        verify(sessionRegistry).purgeOutboundBuffer(sessionId);
        verify(sessionRegistry, never()).emitMessage(any(), any());
    }

    @Test
    @DisplayName("interruptPlayback rejects null sessionId")
    void interruptPlaybackRejectsNullSessionId() {
        assertThatThrownBy(() -> adapter.interruptPlayback(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("sessionId cannot be null");
    }

    @Test
    @DisplayName(
            "interruptPlayback releases queued pooled Netty ByteBufs to refCnt 0 before emitting"
                    + " INTERRUPT")
    void interruptPlaybackReleasesQueuedPooledByteBufsAndEmitsInterrupt() {
        NettyDataBufferFactory pooledFactory =
                new NettyDataBufferFactory(PooledByteBufAllocator.DEFAULT);
        ConcurrentSessionRegistry realRegistry = new ConcurrentSessionRegistry(16);
        WebSocketPlaybackControlAdapter realAdapter =
                new WebSocketPlaybackControlAdapter(realRegistry);

        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession callerWs = mock(WebSocketSession.class);
        when(callerWs.isOpen()).thenReturn(true);
        when(callerWs.textMessage(any()))
                .thenAnswer(
                        inv -> {
                            String text = inv.getArgument(0);
                            DataBuffer buf =
                                    pooledFactory.wrap(text.getBytes(StandardCharsets.UTF_8));
                            return new WebSocketMessage(WebSocketMessage.Type.TEXT, buf);
                        });

        Flux<WebSocketMessage> outboundFlux = realRegistry.registerSession(sessionId, callerWs);

        // Enqueue 3 pooled Netty bot TTS binary frames before subscriber pulls
        NettyDataBuffer buf1 = pooledFactory.allocateBuffer(640);
        buf1.write(new byte[640]);
        NettyDataBuffer buf2 = pooledFactory.allocateBuffer(640);
        buf2.write(new byte[640]);
        NettyDataBuffer buf3 = pooledFactory.allocateBuffer(640);
        buf3.write(new byte[640]);

        ByteBuf native1 = buf1.getNativeBuffer();
        ByteBuf native2 = buf2.getNativeBuffer();
        ByteBuf native3 = buf3.getNativeBuffer();

        assertThat(
                        realRegistry.emitMessage(
                                sessionId,
                                new WebSocketMessage(WebSocketMessage.Type.BINARY, buf1)))
                .isTrue();
        assertThat(
                        realRegistry.emitMessage(
                                sessionId,
                                new WebSocketMessage(WebSocketMessage.Type.BINARY, buf2)))
                .isTrue();
        assertThat(
                        realRegistry.emitMessage(
                                sessionId,
                                new WebSocketMessage(WebSocketMessage.Type.BINARY, buf3)))
                .isTrue();

        assertThat(native1.refCnt()).isEqualTo(1);
        assertThat(native2.refCnt()).isEqualTo(1);
        assertThat(native3.refCnt()).isEqualTo(1);

        realAdapter.interruptPlayback(sessionId);

        assertThat(native1.refCnt()).isZero();
        assertThat(native2.refCnt()).isZero();
        assertThat(native3.refCnt()).isZero();

        StepVerifier.create(outboundFlux.take(1))
                .assertNext(
                        msg -> {
                            assertThat(msg.getType()).isEqualTo(WebSocketMessage.Type.TEXT);
                            assertThat(msg.getPayloadAsText())
                                    .contains("\"op\":\"INTERRUPT\"")
                                    .contains("\"callId\":\"" + sessionId.value() + "\"");
                            NettyBufferReleaser.release(msg);
                        })
                .verifyComplete();

        realRegistry.unregisterSession(sessionId);
    }
}
