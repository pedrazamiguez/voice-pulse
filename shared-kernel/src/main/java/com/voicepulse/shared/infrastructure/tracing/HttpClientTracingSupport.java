package com.voicepulse.shared.infrastructure.tracing;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.net.http.HttpRequest;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Provides Micrometer Observation wrapping and W3C traceparent header injection for {@link
 * java.net.http.HttpClient} calls executed on Virtual Threads.
 */
public final class HttpClientTracingSupport {

    private static final Propagator.Setter<HttpRequest.Builder> HTTP_HEADER_SETTER =
            (carrier, key, value) -> {
                if (carrier != null && key != null && value != null) {
                    carrier.header(key, value);
                }
            };

    private final ObservationRegistry observationRegistry;
    private final Tracer tracer;
    private final Propagator propagator;
    private final boolean enabled;

    private HttpClientTracingSupport(
            ObservationRegistry observationRegistry,
            Tracer tracer,
            Propagator propagator,
            boolean enabled) {
        this.observationRegistry = observationRegistry;
        this.tracer = tracer;
        this.propagator = propagator;
        this.enabled = enabled;
    }

    /** Creates an active {@link HttpClientTracingSupport} backed by Micrometer. */
    public static HttpClientTracingSupport create(
            ObservationRegistry observationRegistry, Tracer tracer, Propagator propagator) {
        return new HttpClientTracingSupport(
                Objects.requireNonNull(observationRegistry, "observationRegistry must not be null"),
                Objects.requireNonNull(tracer, "tracer must not be null"),
                Objects.requireNonNull(propagator, "propagator must not be null"),
                true);
    }

    /** Creates a no-op {@link HttpClientTracingSupport} using the Null Object Pattern. */
    public static HttpClientTracingSupport noOp() {
        return new HttpClientTracingSupport(ObservationRegistry.NOOP, null, null, false);
    }

    /** Injects W3C trace headers from the current trace context into the HTTP request builder. */
    public void injectTraceHeaders(HttpRequest.Builder requestBuilder) {
        if (!enabled || requestBuilder == null || tracer == null || propagator == null) {
            return;
        }
        TraceContext currentContext = tracer.currentTraceContext().context();
        if (currentContext != null) {
            propagator.inject(currentContext, requestBuilder, HTTP_HEADER_SETTER);
        }
    }

    /** Executes an HTTP operation inside a Micrometer {@link Observation} scope. */
    public <T> T executeObserved(
            String observationName, String httpMethod, String targetUri, Supplier<T> action) {
        Objects.requireNonNull(action, "action must not be null");
        if (!enabled) {
            return action.get();
        }
        Observation observation =
                Observation.createNotStarted(
                                Objects.requireNonNull(
                                        observationName, "observationName must not be null"),
                                observationRegistry)
                        .lowCardinalityKeyValue("http.method", httpMethod)
                        .highCardinalityKeyValue("http.url", targetUri)
                        .start();
        try (Observation.Scope ignored = observation.openScope()) {
            return action.get();
        } catch (RuntimeException | Error ex) {
            observation.error(ex);
            throw ex;
        } finally {
            observation.stop();
        }
    }
}
