package com.voicepulse.gateway.infrastructure.registry;

import com.voicepulse.gateway.infrastructure.ws.NettyBufferReleaser;
import com.voicepulse.shared.model.CallSessionId;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * Active caller WebSocket transport endpoint encapsulating a {@link WebSocketSession}, bounded
 * outbound queue, producer-serialized {@link Sinks.Many}, {@link ReentrantLock} (zero Virtual
 * Thread pinning), and downstream backpressure pause state.
 */
public final class CallerWebSocketEndpoint {

    private final CallSessionId sessionId;
    private final WebSocketSession session;
    private final Queue<WebSocketMessage> outboundQueue;
    private final Sinks.Many<WebSocketMessage> outboundSink;
    private final ReentrantLock emitLock = new ReentrantLock();
    private volatile boolean backpressurePaused;

    public CallerWebSocketEndpoint(
            CallSessionId sessionId, WebSocketSession session, int outboundBufferCapacity) {
        this.sessionId = Objects.requireNonNull(sessionId, "sessionId cannot be null");
        this.session = Objects.requireNonNull(session, "session cannot be null");
        if (outboundBufferCapacity <= 0) {
            throw new IllegalArgumentException(
                    "outboundBufferCapacity must be strictly positive, was: "
                            + outboundBufferCapacity);
        }
        this.outboundQueue = new LinkedBlockingQueue<>(outboundBufferCapacity);
        this.outboundSink = Sinks.many().unicast().onBackpressureBuffer(this.outboundQueue);
    }

    public CallSessionId sessionId() {
        return sessionId;
    }

    public WebSocketSession session() {
        return session;
    }

    public boolean isBackpressurePaused() {
        return backpressurePaused;
    }

    public void setBackpressurePaused(boolean backpressurePaused) {
        this.backpressurePaused = backpressurePaused;
    }

    /**
     * Emits a message to the outbound caller stream in a producer-serialized manner without
     * carrier-thread pinning.
     *
     * @param message WebSocket message to enqueue
     * @return Reactor sink emission status
     */
    public Sinks.EmitResult tryEmitNext(WebSocketMessage message) {
        Objects.requireNonNull(message, "message cannot be null");
        emitLock.lock();
        try {
            return outboundSink.tryEmitNext(message);
        } finally {
            emitLock.unlock();
        }
    }

    /**
     * Purges and releases all queued outbound messages without completing the sink.
     *
     * @return number of purged messages
     */
    public int purgeOutboundBuffer() {
        emitLock.lock();
        try {
            int purgedCount = 0;
            WebSocketMessage queued;
            while ((queued = outboundQueue.poll()) != null) {
                NettyBufferReleaser.release(queued);
                purgedCount++;
            }
            return purgedCount;
        } finally {
            emitLock.unlock();
        }
    }

    /** Completes the outbound sink and releases every buffered Netty payload buffer. */
    public void drainAndComplete() {
        emitLock.lock();
        try {
            outboundSink.tryEmitComplete();
            WebSocketMessage queued;
            while ((queued = outboundQueue.poll()) != null) {
                NettyBufferReleaser.release(queued);
            }
        } finally {
            emitLock.unlock();
        }
    }

    /**
     * Exposes the outbound message stream with deterministic Netty buffer discard cleanup.
     *
     * @return outbound WebSocket message flux
     */
    public Flux<WebSocketMessage> outboundFlux() {
        return outboundSink
                .asFlux()
                .doOnDiscard(WebSocketMessage.class, NettyBufferReleaser::release);
    }
}
