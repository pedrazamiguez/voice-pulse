package com.voicepulse.gateway.infrastructure.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;

import com.voicepulse.gateway.domain.model.CallSession;
import com.voicepulse.gateway.infrastructure.ws.NettyBufferReleaser;
import com.voicepulse.shared.model.CallSessionId;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.PooledByteBufAllocator;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.core.io.buffer.NettyDataBuffer;
import org.springframework.core.io.buffer.NettyDataBufferFactory;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class ConcurrentSessionRegistryTest {

    private ConcurrentSessionRegistry registry;
    private DefaultDataBufferFactory bufferFactory;

    @BeforeEach
    void setUp() {
        registry = new ConcurrentSessionRegistry();
        bufferFactory = new DefaultDataBufferFactory();
    }

    @Test
    @DisplayName("Domain SessionRegistryPort methods correctly track CallSession aggregates")
    void domainSessionRegistryPort_tracksCallSessions() {
        CallSessionId sessionId = CallSessionId.generate();
        CallSession session = CallSession.start(sessionId, Instant.now());

        registry.save(session);

        assertThat(registry.findById(sessionId)).contains(session);
        assertThat(registry.exists(sessionId)).isTrue();
        assertThat(registry.activeSessionCount()).isEqualTo(1);

        registry.remove(sessionId);

        assertThat(registry.findById(sessionId)).isEmpty();
        assertThat(registry.exists(sessionId)).isFalse();
        assertThat(registry.activeSessionCount()).isZero();
    }

    @Test
    @DisplayName("registerSession binds WebSocketSession and creates outbound flux")
    void registerSession_bindsWebSocketSessionAndOutboundFlux() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession mockSession = mock(WebSocketSession.class);

        Flux<WebSocketMessage> outboundFlux = registry.registerSession(sessionId, mockSession);

        assertThat(registry.getSession(sessionId)).contains(mockSession);
        assertThat(registry.hasWebSocketSession(sessionId)).isTrue();
        assertThat(registry.activeWebSocketSessionCount()).isEqualTo(1);

        WebSocketMessage message =
                new WebSocketMessage(
                        WebSocketMessage.Type.BINARY, bufferFactory.wrap(new byte[] {1, 2, 3}));

        StepVerifier.create(outboundFlux)
                .then(
                        () -> {
                            boolean emitted = registry.emitMessage(sessionId, message);
                            assertThat(emitted).isTrue();
                        })
                .expectNext(message)
                .then(() -> registry.unregisterSession(sessionId))
                .expectComplete()
                .verify(Duration.ofSeconds(2));

        assertThat(registry.getSession(sessionId)).isEmpty();
        assertThat(registry.hasWebSocketSession(sessionId)).isFalse();
        assertThat(registry.activeWebSocketSessionCount()).isZero();
    }

    @Test
    @DisplayName("emitMessage returns false when session is not registered")
    void emitMessage_returnsFalseForUnknownSession() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketMessage message =
                new WebSocketMessage(
                        WebSocketMessage.Type.BINARY, bufferFactory.wrap(new byte[] {1, 2, 3}));

        boolean emitted = registry.emitMessage(sessionId, message);

        assertThat(emitted).isFalse();
    }

    @Test
    @DisplayName("remove on SessionRegistryPort unregisters both domain and WebSocket sessions")
    void remove_unregistersBothDomainAndWebSocketSessions() {
        CallSessionId sessionId = CallSessionId.generate();
        CallSession session = CallSession.start(sessionId, Instant.now());
        WebSocketSession mockSession = mock(WebSocketSession.class);

        registry.save(session);
        registry.registerSession(sessionId, mockSession);

        assertThat(registry.exists(sessionId)).isTrue();
        assertThat(registry.hasWebSocketSession(sessionId)).isTrue();

        registry.remove(sessionId);

        assertThat(registry.exists(sessionId)).isFalse();
        assertThat(registry.hasWebSocketSession(sessionId)).isFalse();
        assertThat(registry.activeSessionCount()).isZero();
        assertThat(registry.activeWebSocketSessionCount()).isZero();
    }

    @Test
    @DisplayName("Null arguments throw NullPointerException")
    void nullArguments_throwException() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession mockSession = mock(WebSocketSession.class);

        assertThatThrownBy(() -> registry.save(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.findById(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.remove(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.exists(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.registerSession(null, mockSession))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.registerSession(sessionId, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.unregisterSession(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.getSession(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.hasWebSocketSession(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.emitMessage(null, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("Concurrent registrations and emissions execute thread-safely")
    void concurrentOperations_executeThreadSafely() throws InterruptedException {
        int threadCount = 20;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        List<CallSessionId> sessionIds = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            CallSessionId sessionId = CallSessionId.generate();
            sessionIds.add(sessionId);
        }

        for (int i = 0; i < threadCount; i++) {
            CallSessionId id = sessionIds.get(i);
            var unused =
                    executor.submit(
                            () -> {
                                try {
                                    WebSocketSession session = mock(WebSocketSession.class);
                                    Flux<WebSocketMessage> flux =
                                            registry.registerSession(id, session);
                                    flux.subscribe();
                                    WebSocketMessage msg =
                                            new WebSocketMessage(
                                                    WebSocketMessage.Type.BINARY,
                                                    bufferFactory.wrap(new byte[] {0}));
                                    registry.emitMessage(id, msg);
                                } finally {
                                    latch.countDown();
                                }
                            });
        }

        boolean completed = latch.await(5, TimeUnit.SECONDS);
        executor.shutdown();

        assertThat(completed).isTrue();
        await().atMost(Duration.ofSeconds(2))
                .untilAsserted(
                        () ->
                                assertThat(registry.activeWebSocketSessionCount())
                                        .isEqualTo(threadCount));

        for (CallSessionId id : sessionIds) {
            registry.unregisterSession(id);
        }

        await().atMost(Duration.ofSeconds(2))
                .untilAsserted(() -> assertThat(registry.activeWebSocketSessionCount()).isZero());
    }

    @Test
    @DisplayName("Constructors initialize default and custom buffer capacity correctly")
    void constructor_initializesBufferCapacity() {
        ConcurrentSessionRegistry defaultRegistry = new ConcurrentSessionRegistry();
        assertThat(defaultRegistry.getBufferCapacity())
                .isEqualTo(ConcurrentSessionRegistry.DEFAULT_BUFFER_CAPACITY)
                .isEqualTo(8192);

        ConcurrentSessionRegistry customRegistry = new ConcurrentSessionRegistry(4096);
        assertThat(customRegistry.getBufferCapacity()).isEqualTo(4096);

        assertThatThrownBy(() -> new ConcurrentSessionRegistry(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("bufferCapacity must be strictly positive");

        assertThatThrownBy(() -> new ConcurrentSessionRegistry(-10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("bufferCapacity must be strictly positive");
    }

    @Test
    @DisplayName("purgeOutboundBuffer safely drains queued messages and returns count")
    void purgeOutboundBuffer_drainsQueuedMessages() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession mockSession = mock(WebSocketSession.class);

        // Register session but do NOT subscribe to outboundFlux immediately so messages buffer in
        // queue
        registry.registerSession(sessionId, mockSession);

        WebSocketMessage msg1 =
                new WebSocketMessage(
                        WebSocketMessage.Type.BINARY, bufferFactory.wrap(new byte[] {1, 2}));
        WebSocketMessage msg2 =
                new WebSocketMessage(
                        WebSocketMessage.Type.BINARY, bufferFactory.wrap(new byte[] {3, 4}));

        registry.emitMessage(sessionId, msg1);
        registry.emitMessage(sessionId, msg2);

        int purged = registry.purgeOutboundBuffer(sessionId);
        assertThat(purged).isEqualTo(2);

        // Subsequent purge is empty
        assertThat(registry.purgeOutboundBuffer(sessionId)).isZero();

        registry.unregisterSession(sessionId);
    }

    @Test
    @DisplayName("purgeOutboundBuffer returns 0 for unregistered session")
    void purgeOutboundBuffer_unknownSessionReturnsZero() {
        CallSessionId unknownId = CallSessionId.generate();
        assertThat(registry.purgeOutboundBuffer(unknownId)).isZero();
    }

    @Test
    @DisplayName("purgeOutboundBuffer rejects null sessionId")
    void purgeOutboundBuffer_rejectsNullSessionId() {
        assertThatThrownBy(() -> registry.purgeOutboundBuffer(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("sessionId cannot be null");
    }

    @Test
    @DisplayName(
            "emitFinalMessageAndComplete pauses inbound, purges stale buffers, emits final"
                    + " frame, and completes sink")
    void emitFinalMessageAndComplete_purgesStaleBuffersAndCompletesSink() {
        CallSessionId sessionId = CallSessionId.generate();
        WebSocketSession mockSession = mock(WebSocketSession.class);
        NettyDataBufferFactory nettyFactory =
                new NettyDataBufferFactory(PooledByteBufAllocator.DEFAULT);

        Flux<WebSocketMessage> outboundFlux = registry.registerSession(sessionId, mockSession);

        ByteBuf staleBuf1 = PooledByteBufAllocator.DEFAULT.directBuffer(4);
        staleBuf1.writeBytes(new byte[] {1, 2, 3, 4});
        WebSocketMessage stale1 =
                new WebSocketMessage(WebSocketMessage.Type.BINARY, nettyFactory.wrap(staleBuf1));

        ByteBuf staleBuf2 = PooledByteBufAllocator.DEFAULT.directBuffer(4);
        staleBuf2.writeBytes(new byte[] {5, 6, 7, 8});
        WebSocketMessage stale2 =
                new WebSocketMessage(WebSocketMessage.Type.BINARY, nettyFactory.wrap(staleBuf2));

        ByteBuf finalBuf = PooledByteBufAllocator.DEFAULT.directBuffer(8);
        finalBuf.writeBytes("COMPLETE".getBytes(StandardCharsets.UTF_8));
        WebSocketMessage finalMsg =
                new WebSocketMessage(WebSocketMessage.Type.TEXT, nettyFactory.wrap(finalBuf));

        assertThat(registry.emitMessage(sessionId, stale1)).isTrue();
        assertThat(registry.emitMessage(sessionId, stale2)).isTrue();
        assertThat(registry.isGracefullyClosing(sessionId)).isFalse();
        assertThat(registry.isBackpressurePaused(sessionId)).isFalse();

        assertThat(registry.emitFinalMessageAndComplete(sessionId, finalMsg)).isTrue();
        assertThat(registry.isGracefullyClosing(sessionId)).isTrue();
        assertThat(registry.isBackpressurePaused(sessionId)).isTrue();
        assertThat(staleBuf1.refCnt()).isZero();
        assertThat(staleBuf2.refCnt()).isZero();
        assertThat(finalBuf.refCnt()).isEqualTo(1);

        StepVerifier.create(outboundFlux)
                .expectNextMatches(
                        msg -> {
                            boolean matches = msg == finalMsg;
                            NettyBufferReleaser.release(msg);
                            return matches;
                        })
                .expectComplete()
                .verify(Duration.ofSeconds(2));

        assertThat(finalBuf.refCnt()).isZero();
        registry.unregisterSession(sessionId);
    }

    @Test
    @DisplayName("emitFinalMessageAndComplete releases Netty buffer when session is missing")
    void emitFinalMessageAndComplete_unknownSessionReleasesBuffer() {
        CallSessionId unknownId = CallSessionId.generate();
        NettyDataBufferFactory nettyFactory =
                new NettyDataBufferFactory(PooledByteBufAllocator.DEFAULT);
        ByteBuf buf = PooledByteBufAllocator.DEFAULT.directBuffer(4);
        buf.writeBytes(new byte[] {9, 8, 7, 6});
        NettyDataBuffer wrapped = nettyFactory.wrap(buf);
        WebSocketMessage msg = new WebSocketMessage(WebSocketMessage.Type.TEXT, wrapped);

        assertThat(registry.emitFinalMessageAndComplete(unknownId, msg)).isFalse();
        assertThat(buf.refCnt()).isZero();
        assertThat(registry.isGracefullyClosing(unknownId)).isFalse();
    }
}
