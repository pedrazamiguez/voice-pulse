package com.voicepulse.gateway.infrastructure.tracing;

import com.voicepulse.shared.infrastructure.tracing.W3cTraceConstants;
import com.voicepulse.shared.model.CallSessionId;
import io.micrometer.tracing.BaggageInScope;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.util.Objects;
import org.springframework.http.HttpHeaders;
import org.springframework.web.reactive.socket.WebSocketSession;

/**
 * Micrometer-backed {@link WebSocketTraceBridge} that extracts W3C {@code traceparent} headers on
 * WebSocket handshakes, keeps the session trace context active for downstream Kafka header
 * injection, and samples per-frame child spans at the configured interval.
 */
public final class MicrometerWebSocketTraceBridge implements WebSocketTraceBridge {

    private static final Propagator.Getter<HttpHeaders> HEADERS_GETTER =
            (carrier, key) -> carrier != null ? carrier.getFirst(key) : null;

    private final Tracer tracer;
    private final Propagator propagator;
    private final int audioFrameSampleInterval;

    public MicrometerWebSocketTraceBridge(
            Tracer tracer, Propagator propagator, int audioFrameSampleInterval) {
        this.tracer = Objects.requireNonNull(tracer, "tracer must not be null");
        this.propagator = Objects.requireNonNull(propagator, "propagator must not be null");
        if (audioFrameSampleInterval <= 0) {
            throw new IllegalArgumentException(
                    "audioFrameSampleInterval must be positive, got: " + audioFrameSampleInterval);
        }
        this.audioFrameSampleInterval = audioFrameSampleInterval;
    }

    @Override
    public WebSocketTraceSession startSession(WebSocketSession session, CallSessionId callId) {
        Objects.requireNonNull(session, "session must not be null");
        Objects.requireNonNull(callId, "callId must not be null");

        HttpHeaders headers = session.getHandshakeInfo().getHeaders();
        Span sessionSpan =
                propagator
                        .extract(headers, HEADERS_GETTER)
                        .name("ws.call.session")
                        .kind(Span.Kind.SERVER)
                        .tag(W3cTraceConstants.CALL_ID_BAGGAGE_KEY, callId.toString())
                        .start();
        return new WebSocketTraceSession(sessionSpan, callId);
    }

    @Override
    public void runInFrameScope(
            WebSocketTraceSession traceSession, long sequenceNumber, Runnable action) {
        Objects.requireNonNull(traceSession, "traceSession must not be null");
        Objects.requireNonNull(action, "action must not be null");

        try (Tracer.SpanInScope ignored = tracer.withSpan(traceSession.sessionSpan());
                BaggageInScope baggage =
                        tracer.createBaggageInScope(
                                traceSession.sessionSpan().context(),
                                W3cTraceConstants.CALL_ID_BAGGAGE_KEY,
                                traceSession.callId().toString())) {
            if (sequenceNumber % audioFrameSampleInterval == 0) {
                Span nextSpan = tracer.nextSpan(traceSession.sessionSpan());
                if (nextSpan == null) {
                    action.run();
                    return;
                }
                Span frameSpan =
                        nextSpan.name("ws.audio.frame")
                                .tag(
                                        W3cTraceConstants.CALL_ID_BAGGAGE_KEY,
                                        traceSession.callId().toString())
                                .tag("audio.sequence", Long.toString(sequenceNumber))
                                .start();
                try (Tracer.SpanInScope frameScope = tracer.withSpan(frameSpan)) {
                    action.run();
                } catch (RuntimeException | Error ex) {
                    frameSpan.error(ex);
                    throw ex;
                } finally {
                    frameSpan.end();
                }
            } else {
                action.run();
            }
        }
    }

    @Override
    public void closeSession(WebSocketTraceSession traceSession) {
        if (traceSession != null) {
            traceSession.sessionSpan().end();
        }
    }
}
