package com.voicepulse.gateway.infrastructure.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.shared.model.CallSessionId;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.PooledByteBufAllocator;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.NettyDataBuffer;
import org.springframework.core.io.buffer.NettyDataBufferFactory;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;

@ExtendWith(MockitoExtension.class)
@DisplayName("WebSocketBotAudioDeliveryAdapter Unit Tests")
class WebSocketBotAudioDeliveryAdapterTest {

    private final NettyDataBufferFactory bufferFactory =
            new NettyDataBufferFactory(PooledByteBufAllocator.DEFAULT);

    @Mock private ConcurrentSessionRegistry sessionRegistry;

    @InjectMocks private WebSocketBotAudioDeliveryAdapter adapter;

    @Test
    @DisplayName(
            "deliverAudioFrame allocates pooled NettyDataBuffer, copies PCM bytes, and emits to"
                    + " registry")
    void deliversPooledBinaryMessageToOpenSession() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession callerWs = mockBinarySession(true);
        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.of(callerWs));
        when(sessionRegistry.emitMessage(eq(sessionId), any(WebSocketMessage.class)))
                .thenReturn(true);

        byte[] pcmData = new byte[] {10, 20, 30, 40, 50, 60};
        boolean delivered = adapter.deliverAudioFrame(sessionId, pcmData);

        assertThat(delivered).isTrue();
        ArgumentCaptor<WebSocketMessage> messageCaptor =
                ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(sessionRegistry).emitMessage(eq(sessionId), messageCaptor.capture());
        WebSocketMessage emitted = messageCaptor.getValue();
        assertThat(emitted.getType()).isEqualTo(WebSocketMessage.Type.BINARY);

        NettyDataBuffer nettyBuffer = (NettyDataBuffer) emitted.getPayload();
        ByteBuf nativeBuf = nettyBuffer.getNativeBuffer();
        assertThat(nativeBuf.refCnt()).isEqualTo(1);
        byte[] actual = new byte[nettyBuffer.readableByteCount()];
        nettyBuffer.read(actual);
        assertThat(actual).isEqualTo(pcmData);

        NettyBufferReleaser.release(emitted);
        assertThat(nativeBuf.refCnt()).isZero();
    }

    @Test
    @DisplayName("deliverAudioFrame returns false without allocating when session is missing")
    void returnsFalseWithoutAllocatingWhenSessionMissing() {
        CallSessionId sessionId = CallSessionId.generate();
        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.empty());

        boolean delivered = adapter.deliverAudioFrame(sessionId, new byte[] {1, 2});

        assertThat(delivered).isFalse();
        verify(sessionRegistry, never()).emitMessage(any(), any());
    }

    @Test
    @DisplayName("deliverAudioFrame returns false without allocating when session is closed")
    void returnsFalseWithoutAllocatingWhenSessionClosed() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession closedWs = mock(WebSocketSession.class);
        when(closedWs.isOpen()).thenReturn(false);
        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.of(closedWs));

        boolean delivered = adapter.deliverAudioFrame(sessionId, new byte[] {1, 2});

        assertThat(delivered).isFalse();
        verify(closedWs, never()).binaryMessage(any());
        verify(sessionRegistry, never()).emitMessage(any(), any());
    }

    @Test
    @DisplayName("deliverAudioFrame returns false without allocating for empty PCM payload")
    void returnsFalseWithoutAllocatingForEmptyPayload() {
        CallSessionId sessionId = CallSessionId.generate();

        boolean delivered = adapter.deliverAudioFrame(sessionId, new byte[0]);

        assertThat(delivered).isFalse();
        verify(sessionRegistry, never()).getSession(any());
        verify(sessionRegistry, never()).emitMessage(any(), any());
    }

    @Test
    @DisplayName("deliverAudioFrame releases Netty ByteBuf to refCnt 0 when emitMessage fails")
    void releasesBufferOnEmitFailure() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession callerWs = mockBinarySession(true);
        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.of(callerWs));
        when(sessionRegistry.emitMessage(eq(sessionId), any(WebSocketMessage.class)))
                .thenReturn(false);

        boolean delivered = adapter.deliverAudioFrame(sessionId, new byte[] {1, 2, 3, 4});

        assertThat(delivered).isFalse();
        ArgumentCaptor<WebSocketMessage> messageCaptor =
                ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(sessionRegistry).emitMessage(eq(sessionId), messageCaptor.capture());
        NettyDataBuffer nettyBuffer = (NettyDataBuffer) messageCaptor.getValue().getPayload();
        assertThat(nettyBuffer.getNativeBuffer().refCnt()).isZero();
    }

    @Test
    @DisplayName("deliverAudioFrame releases Netty ByteBuf to refCnt 0 when emitMessage throws")
    void releasesBufferWhenEmitThrows() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession callerWs = mockBinarySession(true);
        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.of(callerWs));
        when(sessionRegistry.emitMessage(eq(sessionId), any(WebSocketMessage.class)))
                .thenThrow(new IllegalStateException("sink failure"));

        assertThatThrownBy(() -> adapter.deliverAudioFrame(sessionId, new byte[] {1, 2, 3, 4}))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sink failure");

        ArgumentCaptor<WebSocketMessage> messageCaptor =
                ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(sessionRegistry).emitMessage(eq(sessionId), messageCaptor.capture());
        NettyDataBuffer nettyBuffer = (NettyDataBuffer) messageCaptor.getValue().getPayload();
        assertThat(nettyBuffer.getNativeBuffer().refCnt()).isZero();
    }

    @Test
    @DisplayName("deliverAudioFrame releases allocated buffer if buffer write fails")
    @SuppressWarnings("unchecked")
    void releasesBufferWhenWriteFails() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession callerWs = mock(WebSocketSession.class);
        when(callerWs.isOpen()).thenReturn(true);
        NettyDataBuffer allocated = bufferFactory.allocateBuffer(4);
        NettyDataBuffer spyBuffer = spy(allocated);
        doThrow(new IllegalStateException("write error")).when(spyBuffer).write(any(byte[].class));

        when(sessionRegistry.getSession(sessionId)).thenReturn(Optional.of(callerWs));
        when(callerWs.binaryMessage(any()))
                .thenAnswer(
                        inv -> {
                            Function<DataBufferFactory, DataBuffer> fn = inv.getArgument(0);
                            DataBufferFactory throwFactory = mock(DataBufferFactory.class);
                            when(throwFactory.allocateBuffer(4)).thenReturn(spyBuffer);
                            return new WebSocketMessage(
                                    WebSocketMessage.Type.BINARY, fn.apply(throwFactory));
                        });

        assertThatThrownBy(() -> adapter.deliverAudioFrame(sessionId, new byte[] {1, 2, 3, 4}))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("write error");

        assertThat(allocated.getNativeBuffer().refCnt()).isZero();
    }

    @Test
    @DisplayName("deliverAudioFrame rejects null arguments")
    void rejectsNullArguments() {
        CallSessionId sessionId = CallSessionId.generate();

        assertThatThrownBy(() -> adapter.deliverAudioFrame(null, new byte[] {1, 2}))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("sessionId cannot be null");

        assertThatThrownBy(() -> adapter.deliverAudioFrame(sessionId, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("pcmData cannot be null");
    }

    @SuppressWarnings("unchecked")
    private WebSocketSession mockBinarySession(boolean open) {
        WebSocketSession ws = mock(WebSocketSession.class);
        when(ws.isOpen()).thenReturn(open);
        when(ws.binaryMessage(any()))
                .thenAnswer(
                        inv -> {
                            Function<DataBufferFactory, DataBuffer> fn = inv.getArgument(0);
                            return new WebSocketMessage(
                                    WebSocketMessage.Type.BINARY, fn.apply(bufferFactory));
                        });
        return ws;
    }
}
