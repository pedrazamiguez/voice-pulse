package com.voicepulse.conversation.infrastructure.tracing;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.voicepulse.conversation.infrastructure.ai.OpenAiCompatibleChatClient;
import com.voicepulse.conversation.infrastructure.ai.config.AiInferenceProperties;
import com.voicepulse.conversation.infrastructure.ai.config.AiProcessingMode;
import com.voicepulse.conversation.infrastructure.ai.dto.ChatCompletionResponse;
import com.voicepulse.conversation.infrastructure.ai.dto.ChatMessageDto;
import com.voicepulse.shared.infrastructure.kafka.serializer.KafkaJsonCodecProvider;
import com.voicepulse.shared.infrastructure.tracing.ContextPropagatingExecutor;
import com.voicepulse.shared.infrastructure.tracing.HttpClientTracingSupport;
import com.voicepulse.shared.infrastructure.tracing.W3cTraceConstants;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OpenAiCompatibleChatClientTracingWireMockTest {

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
    void shouldInjectW3cTraceParentHeaderIntoChatCompletionRequest() {
        SimpleTracer tracer = new SimpleTracer();
        ContextRegistry.getInstance()
                .registerThreadLocalAccessor(
                        "simple-tracer-ai-test",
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

        AiInferenceProperties properties =
                new AiInferenceProperties(
                        AiProcessingMode.LIVE,
                        wireMockServer.baseUrl() + "/v1/chat/completions",
                        "llama3.1",
                        Duration.ofSeconds(2),
                        "");
        OpenAiCompatibleChatClient chatClient =
                new OpenAiCompatibleChatClient(
                        HttpClient.newHttpClient(),
                        executor,
                        KafkaJsonCodecProvider.objectMapper(),
                        properties,
                        tracingSupport);

        wireMockServer.stubFor(
                post(urlEqualTo("/v1/chat/completions"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(
                                                """
{
  "id": "chatcmpl-1",
  "choices": [
    {
      "index": 0,
      "message": {
        "role": "assistant",
        "content": "Please provide your booking reference."
      },
      "finish_reason": "stop"
    }
  ]
}
""")));

        SimpleSpan span = tracer.nextSpan().name("ai.turn").start();
        String expectedTraceparent =
                "00-" + span.context().traceId() + "-" + span.context().spanId() + "-01";

        try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
            ChatCompletionResponse response =
                    chatClient.complete(
                            List.of(
                                    new ChatMessageDto(
                                            "user", "My flight was canceled.", null, null, null)),
                            List.of());
            assertThat(response.choices()).hasSize(1);
        } finally {
            span.end();
        }

        wireMockServer.verify(
                postRequestedFor(urlEqualTo("/v1/chat/completions"))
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
