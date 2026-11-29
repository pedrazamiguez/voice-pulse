package com.voicepulse.shared.infrastructure.tracing;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;

/** Injects and extracts W3C Trace Context headers into and from Kafka {@link Headers}. */
public final class KafkaHeadersTracePropagator {

    private static final Propagator.Setter<Headers> KAFKA_HEADER_SETTER =
            (carrier, key, value) -> {
                if (carrier == null || key == null || value == null) {
                    return;
                }
                carrier.remove(key);
                carrier.add(key, value.getBytes(StandardCharsets.UTF_8));
            };

    private static final Propagator.Getter<Headers> KAFKA_HEADER_GETTER =
            (carrier, key) -> {
                if (carrier == null || key == null) {
                    return null;
                }
                Header header = carrier.lastHeader(key);
                if (header == null || header.value() == null) {
                    return null;
                }
                return new String(header.value(), StandardCharsets.UTF_8);
            };

    private final Tracer tracer;
    private final Propagator propagator;
    private final boolean enabled;

    private KafkaHeadersTracePropagator(Tracer tracer, Propagator propagator, boolean enabled) {
        this.tracer = tracer;
        this.propagator = propagator;
        this.enabled = enabled;
    }

    /** Creates an active {@link KafkaHeadersTracePropagator}. */
    public static KafkaHeadersTracePropagator create(Tracer tracer, Propagator propagator) {
        return new KafkaHeadersTracePropagator(
                Objects.requireNonNull(tracer, "tracer must not be null"),
                Objects.requireNonNull(propagator, "propagator must not be null"),
                true);
    }

    /** Creates a no-op propagator for test or disabled-tracing configurations. */
    public static KafkaHeadersTracePropagator noOp() {
        return new KafkaHeadersTracePropagator(null, null, false);
    }

    /** Injects the current trace context into the supplied Kafka record headers. */
    public void injectCurrentContext(Headers headers) {
        if (!enabled || headers == null) {
            return;
        }
        TraceContext currentContext = tracer.currentTraceContext().context();
        if (currentContext == null) {
            return;
        }
        propagator.inject(currentContext, headers, KAFKA_HEADER_SETTER);
    }

    /**
     * Extracts W3C trace context from Kafka headers and starts a new consumer span. Returns {@link
     * Span#NOOP} when tracing is disabled or headers are null.
     */
    public Span extractAndStartSpan(Headers headers, String spanName) {
        if (!enabled || headers == null) {
            return Span.NOOP;
        }
        Span.Builder builder = propagator.extract(headers, KAFKA_HEADER_GETTER);
        return builder.name(Objects.requireNonNull(spanName, "spanName must not be null"))
                .kind(Span.Kind.CONSUMER)
                .start();
    }
}
