package com.voicepulse.gateway.infrastructure.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.voicepulse.shared.infrastructure.tracing.W3cTraceConstants;
import com.voicepulse.shared.model.CallSessionId;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.propagation.Propagator;
import io.micrometer.tracing.test.simple.SimpleSpan;
import io.micrometer.tracing.test.simple.SimpleTracer;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.reactive.socket.HandshakeInfo;
import org.springframework.web.reactive.socket.WebSocketSession;

class MicrometerWebSocketTraceBridgeTest {

    @Test
    void shouldExtractTraceParentAndSampleFrameSpansAtConfiguredInterval() {
        SimpleTracer tracer = new SimpleTracer();
        Propagator propagator = new StubW3cPropagator(tracer);
        MicrometerWebSocketTraceBridge bridge =
                new MicrometerWebSocketTraceBridge(tracer, propagator, 2);

        String expectedTraceId = "0123456789abcdef0123456789abcdef";
        HttpHeaders headers = new HttpHeaders();
        headers.add(
                W3cTraceConstants.TRACEPARENT_HEADER,
                "00-" + expectedTraceId + "-0123456789abcdef-01");

        WebSocketSession session = mock(WebSocketSession.class);
        HandshakeInfo handshakeInfo = mock(HandshakeInfo.class);
        when(session.getHandshakeInfo()).thenReturn(handshakeInfo);
        when(handshakeInfo.getHeaders()).thenReturn(headers);

        CallSessionId callId = CallSessionId.generate();
        WebSocketTraceSession traceSession = bridge.startSession(session, callId);

        AtomicReference<String> frame0SpanId = new AtomicReference<>();
        AtomicReference<String> frame1SpanId = new AtomicReference<>();
        AtomicReference<String> frame0TraceId = new AtomicReference<>();

        bridge.runInFrameScope(
                traceSession,
                0L,
                () -> {
                    frame0TraceId.set(tracer.currentSpan().context().traceId());
                    frame0SpanId.set(tracer.currentSpan().context().spanId());
                });
        bridge.runInFrameScope(
                traceSession, 1L, () -> frame1SpanId.set(tracer.currentSpan().context().spanId()));

        bridge.closeSession(traceSession);

        assertThat(frame0TraceId.get()).isEqualTo(expectedTraceId);
        // Frame 0 is sampled (child span), frame 1 reuses session span
        assertThat(frame0SpanId.get()).isNotEqualTo(traceSession.sessionSpan().context().spanId());
        assertThat(frame1SpanId.get()).isEqualTo(traceSession.sessionSpan().context().spanId());
        assertThat(tracer.getSpans().stream().map(SimpleSpan::getName))
                .contains("ws.call.session", "ws.audio.frame");
    }

    private static final class StubW3cPropagator implements Propagator {

        private final SimpleTracer tracer;

        private StubW3cPropagator(SimpleTracer tracer) {
            this.tracer = tracer;
        }

        @Override
        public List<String> fields() {
            return List.of(W3cTraceConstants.TRACEPARENT_HEADER);
        }

        @Override
        public <C> void inject(TraceContext context, C carrier, Setter<C> setter) {
            // Not needed for extraction test
        }

        @Override
        public <C> Span.Builder extract(C carrier, Getter<C> getter) {
            String traceparent = getter.get(carrier, W3cTraceConstants.TRACEPARENT_HEADER);
            if (traceparent == null) {
                return tracer.spanBuilder();
            }
            String[] parts = traceparent.split("-");
            TraceContext parent =
                    tracer.traceContextBuilder()
                            .traceId(parts[1])
                            .spanId(parts[2])
                            .sampled(true)
                            .build();
            return tracer.spanBuilder().setParent(parent);
        }
    }
}
