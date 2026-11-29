package com.voicepulse.conversation.infrastructure.tracing;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.voicepulse.conversation.domain.model.CustomerProfile;
import com.voicepulse.conversation.infrastructure.mcp.McpCrmClientAdapter;
import com.voicepulse.conversation.infrastructure.mcp.config.McpClientProperties;
import com.voicepulse.conversation.infrastructure.mcp.mapper.McpCrmMapper;
import com.voicepulse.shared.infrastructure.kafka.serializer.KafkaJsonCodecProvider;
import com.voicepulse.shared.infrastructure.tracing.ContextPropagatingExecutor;
import com.voicepulse.shared.infrastructure.tracing.HttpClientTracingSupport;
import com.voicepulse.shared.infrastructure.tracing.W3cTraceConstants;
import com.voicepulse.shared.model.Pnr;
import io.micrometer.context.ContextRegistry;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import io.micrometer.tracing.test.simple.SimpleSpan;
import io.micrometer.tracing.test.simple.SimpleTracer;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

class McpTracingWireMockTest {

    private WireMockServer wireMockServer;
    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        wireMockServer = new WireMockServer(wireMockConfig().dynamicPort());
        wireMockServer.start();
        executor = ContextPropagatingExecutor.wrap(Executors.newVirtualThreadPerTaskExecutor());
    }

    @AfterEach
    void tearDown() {
        executor.close();
        wireMockServer.stop();
    }

    @Test
    void shouldInjectW3cTraceParentHeaderIntoMcpHttpRequest() {
        SimpleTracer tracer = new SimpleTracer();
        ContextRegistry.getInstance()
                .registerThreadLocalAccessor(
                        "simple-tracer-mcp-test",
                        tracer::currentSpan,
                        span -> {
                            if (span != null) {
                                tracer.withSpan(span);
                            }
                        },
                        () -> tracer.withSpan(null));
        Propagator propagator = new StubW3cPropagator(tracer);
        HttpClientTracingSupport tracingSupport =
                HttpClientTracingSupport.create(ObservationRegistry.create(), tracer, propagator);

        McpClientProperties properties =
                new McpClientProperties(
                        wireMockServer.baseUrl(),
                        "http://localhost:8092",
                        "http://localhost:8093",
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(2));
        McpCrmClientAdapter adapter =
                new McpCrmClientAdapter(
                        HttpClient.newHttpClient(),
                        executor,
                        KafkaJsonCodecProvider.objectMapper(),
                        properties,
                        Mappers.getMapper(McpCrmMapper.class),
                        tracingSupport);

        wireMockServer.stubFor(
                post(urlEqualTo("/tools/lookup_customer")).willReturn(aResponse().withStatus(404)));

        SimpleSpan span = tracer.nextSpan().name("test.parent").start();
        String expectedTraceparent =
                "00-" + span.context().traceId() + "-" + span.context().spanId() + "-01";

        try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
            Optional<CustomerProfile> result = adapter.lookupCustomerByPnr(new Pnr("A8F9X2"));
            assertThat(result).isEmpty();
        } finally {
            span.end();
        }

        wireMockServer.verify(
                postRequestedFor(urlEqualTo("/tools/lookup_customer"))
                        .withHeader(
                                W3cTraceConstants.TRACEPARENT_HEADER,
                                equalTo(expectedTraceparent)));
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
            setter.set(
                    carrier,
                    W3cTraceConstants.TRACEPARENT_HEADER,
                    "00-" + context.traceId() + "-" + context.spanId() + "-01");
        }

        @Override
        public <C> Span.Builder extract(C carrier, Getter<C> getter) {
            return tracer.spanBuilder();
        }
    }
}
