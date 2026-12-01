package com.voicepulse.shared.infrastructure.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import io.micrometer.tracing.test.simple.SimpleSpan;
import io.micrometer.tracing.test.simple.SimpleTracer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.junit.jupiter.api.Test;

class KafkaHeadersTracePropagatorTest {

    @Test
    void shouldInjectAndExtractTraceParentAcrossKafkaHeaders() {
        SimpleTracer tracer = new SimpleTracer();
        Propagator w3cPropagator = new StubW3cPropagator(tracer);
        KafkaHeadersTracePropagator propagator =
                KafkaHeadersTracePropagator.create(tracer, w3cPropagator);

        SimpleSpan rootSpan = tracer.nextSpan().name("ws.session").start();
        RecordHeaders headers = new RecordHeaders();

        try (Tracer.SpanInScope ignored = tracer.withSpan(rootSpan)) {
            propagator.injectCurrentContext(headers);
        } finally {
            rootSpan.end();
        }

        assertThat(headers.lastHeader(W3cTraceConstants.TRACEPARENT_HEADER)).isNotNull();
        String injected =
                new String(
                        headers.lastHeader(W3cTraceConstants.TRACEPARENT_HEADER).value(),
                        StandardCharsets.UTF_8);
        assertThat(injected).contains(rootSpan.context().traceId());

        Span consumerSpan = propagator.extractAndStartSpan(headers, "kafka.consume");
        try {
            assertThat(consumerSpan.context().traceId()).isEqualTo(rootSpan.context().traceId());
        } finally {
            consumerSpan.end();
        }
    }

    @Test
    void shouldBeNoOpWhenDisabledOrHeadersNull() {
        KafkaHeadersTracePropagator noOp = KafkaHeadersTracePropagator.noOp();
        Headers headers = new RecordHeaders();

        noOp.injectCurrentContext(headers);
        Span span = noOp.extractAndStartSpan(headers, "kafka.consume");

        assertThat(headers.toArray()).isEmpty();
        assertThat(span).isEqualTo(Span.NOOP);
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
            String value = "00-" + context.traceId() + "-" + context.spanId() + "-01";
            setter.set(carrier, W3cTraceConstants.TRACEPARENT_HEADER, value);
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
