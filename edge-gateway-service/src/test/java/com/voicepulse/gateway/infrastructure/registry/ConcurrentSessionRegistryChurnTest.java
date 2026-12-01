package com.voicepulse.gateway.infrastructure.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.voicepulse.gateway.domain.model.CallSession;
import com.voicepulse.shared.model.CallSessionId;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.util.ResourceLeakDetector;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.NettyDataBufferFactory;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;

@DisplayName("ConcurrentSessionRegistry Churn & PARANOID Netty Leak Tests")
class ConcurrentSessionRegistryChurnTest {

    @Test
    @DisplayName(
            "High-concurrency session register, reconnect, emit, and remove leaves zero ByteBuf"
                    + " leaks and zero active sessions")
    void highConcurrencyChurn_zeroByteBufLeaksAndZeroActiveSessions() {
        ResourceLeakDetector.setLevel(ResourceLeakDetector.Level.PARANOID);
        PooledByteBufAllocator allocator = PooledByteBufAllocator.DEFAULT;
        NettyDataBufferFactory bufferFactory = new NettyDataBufferFactory(allocator);
        ConcurrentSessionRegistry registry = new ConcurrentSessionRegistry(16, 2048);

        int sessionCount = 500;
        List<ByteBuf> allocatedBuffers = new ArrayList<>(sessionCount * 3);

        for (int i = 0; i < sessionCount; i++) {
            CallSessionId sessionId = CallSessionId.generate();
            registry.save(CallSession.start(sessionId, Instant.now()));

            WebSocketSession ws1 = mock(WebSocketSession.class);
            registry.registerSession(sessionId, ws1);

            ByteBuf buf1 = allocator.directBuffer(160);
            buf1.writeBytes(new byte[160]);
            allocatedBuffers.add(buf1);
            registry.emitMessage(
                    sessionId,
                    new WebSocketMessage(WebSocketMessage.Type.BINARY, bufferFactory.wrap(buf1)));

            // Reconnect overwrites ws1 and must drain buf1 without leaking
            WebSocketSession ws2 = mock(WebSocketSession.class);
            registry.registerSession(sessionId, ws2);

            ByteBuf buf2 = allocator.directBuffer(160);
            buf2.writeBytes(new byte[160]);
            allocatedBuffers.add(buf2);
            registry.emitMessage(
                    sessionId,
                    new WebSocketMessage(WebSocketMessage.Type.BINARY, bufferFactory.wrap(buf2)));

            // Remove must evict both CallSession and endpoint, draining buf2
            registry.remove(sessionId);
        }

        assertThat(registry.activeSessionCount()).isZero();
        assertThat(registry.activeWebSocketSessionCount()).isZero();
        assertThat(allocatedBuffers).allSatisfy(buf -> assertThat(buf.refCnt()).isZero());
    }
}
