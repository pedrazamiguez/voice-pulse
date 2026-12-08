package com.voicepulse.conversation.infrastructure.stt;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.voicepulse.conversation.application.audio.OutboundAudioStreamingService;
import com.voicepulse.conversation.application.audio.OutboundPlaybackRegistry;
import com.voicepulse.conversation.application.dialog.DisruptionTriageCoordinator;
import com.voicepulse.conversation.application.registry.BargeInGateRegistry;
import com.voicepulse.conversation.application.registry.ConversationSessionRegistry;
import com.voicepulse.conversation.application.registry.SpeechUtteranceBufferRegistry;
import com.voicepulse.conversation.application.service.ConversationOrchestratorService;
import com.voicepulse.conversation.domain.audio.PcmFrameChunker;
import com.voicepulse.conversation.domain.model.DialogTurnResult;
import com.voicepulse.conversation.domain.ports.outbound.CallControlDispatcherPort;
import com.voicepulse.conversation.domain.ports.outbound.ConversationDialogProcessorPort;
import com.voicepulse.conversation.domain.ports.outbound.ConversationStatePublisherPort;
import com.voicepulse.conversation.domain.ports.outbound.SyntheticInferenceDelayPort;
import com.voicepulse.conversation.domain.statemachine.CallSessionState;
import com.voicepulse.conversation.domain.statemachine.ConversationSession;
import com.voicepulse.conversation.domain.vad.BargeInEvaluator;
import com.voicepulse.conversation.domain.vad.BargeInGateConfig;
import com.voicepulse.conversation.domain.vad.SpeechUtteranceBufferConfig;
import com.voicepulse.conversation.domain.vad.SyntheticAudioTestFactory;
import com.voicepulse.conversation.infrastructure.fallback.NoOpOutboundAudioPublisherPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpTextToSpeechPort;
import com.voicepulse.conversation.infrastructure.stt.config.SttClientProperties;
import com.voicepulse.conversation.infrastructure.stt.config.SttProcessingMode;
import com.voicepulse.shared.infrastructure.kafka.serializer.KafkaJsonCodecProvider;
import com.voicepulse.shared.infrastructure.tracing.ContextPropagatingExecutor;
import com.voicepulse.shared.infrastructure.tracing.HttpClientTracingSupport;
import com.voicepulse.shared.infrastructure.tracing.W3cTraceConstants;
import com.voicepulse.shared.model.AudioChunk;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.CallSessionId;
import io.micrometer.context.ContextRegistry;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import io.micrometer.tracing.test.simple.SimpleSpan;
import io.micrometer.tracing.test.simple.SimpleTracer;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("OpenAiCompatibleSttAdapter WireMock Integration Tests")
class OpenAiCompatibleSttAdapterWireMockTest {

    private WireMockServer wireMockServer;
    private ExecutorService virtualThreadExecutor;

    @Mock private ConversationDialogProcessorPort dialogProcessor;
    @Mock private BargeInEvaluator bargeInEvaluator;
    @Mock private CallControlDispatcherPort callControlDispatcher;
    @Mock private ConversationStatePublisherPort statePublisher;
    @Mock private SyntheticInferenceDelayPort syntheticInferenceDelayPort;
    @Mock private DisruptionTriageCoordinator triageCoordinator;

    @BeforeEach
    void setUp() {
        wireMockServer = new WireMockServer(wireMockConfig().dynamicPort());
        wireMockServer.start();
        virtualThreadExecutor =
                ContextPropagatingExecutor.wrap(Executors.newVirtualThreadPerTaskExecutor());
    }

    @AfterEach
    void tearDown() {
        virtualThreadExecutor.close();
        wireMockServer.stop();
    }

    @Test
    @DisplayName(
            "Posts WAV multipart request with model, language, Bearer token, and W3C traceparent")
    void transcribe_postsValidWavMultipartAndReturnsRecognizedText() {
        SimpleTracer tracer = new SimpleTracer();
        ContextRegistry.getInstance()
                .registerThreadLocalAccessor(
                        "simple-tracer-stt-test",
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

        OpenAiCompatibleSttAdapter adapter =
                createAdapter(Duration.ofSeconds(2), "stt-secret-key", tracingSupport);

        wireMockServer.stubFor(
                post(urlEqualTo("/v1/audio/transcriptions"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody("{\"text\": \" Alpha 8 Foxtrot 9 Xray 2 \"}")));

        byte[] speech = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 8000);
        SimpleSpan span = tracer.nextSpan().name("stt.transcribe").start();
        String expectedTraceparent =
                "00-" + span.context().traceId() + "-" + span.context().spanId() + "-01";

        Optional<String> transcript;
        try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
            transcript = adapter.transcribe(CallId.generate(), speech, AudioFormat.PCM_16KHZ_MONO);
        } finally {
            span.end();
        }

        assertThat(transcript).contains("Alpha 8 Foxtrot 9 Xray 2");

        wireMockServer.verify(
                1,
                postRequestedFor(urlEqualTo("/v1/audio/transcriptions"))
                        .withHeader("Content-Type", containing("multipart/form-data; boundary="))
                        .withHeader("Authorization", equalTo("Bearer stt-secret-key"))
                        .withHeader(
                                W3cTraceConstants.TRACEPARENT_HEADER,
                                equalTo(expectedTraceparent)));

        List<LoggedRequest> requests =
                wireMockServer.findAll(postRequestedFor(urlEqualTo("/v1/audio/transcriptions")));
        String bodyText = new String(requests.getFirst().getBody(), StandardCharsets.ISO_8859_1);
        assertThat(bodyText)
                .contains("name=\"file\"; filename=\"utterance.wav\"")
                .contains("Content-Type: audio/wav")
                .contains("RIFF")
                .contains("WAVE")
                .contains("Systran/faster-whisper-small")
                .contains("name=\"language\"\r\n\r\nen")
                .contains("name=\"response_format\"\r\n\r\njson");
    }

    @Test
    @DisplayName("Returns empty Optional for blank transcript, HTTP 5xx, timeout, and bad JSON")
    void transcribe_resilienceAndBlankHandling_returnsEmptyWithoutThrowing() {
        OpenAiCompatibleSttAdapter adapter =
                createAdapter(Duration.ofMillis(250), "", HttpClientTracingSupport.noOp());
        byte[] speech = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 8000);
        CallId callId = CallId.generate();

        // 1. Blank transcript JSON
        wireMockServer.stubFor(
                post(urlEqualTo("/v1/audio/transcriptions"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody("{\"text\": \"   \"}")));
        assertThat(adapter.transcribe(callId, speech, AudioFormat.PCM_16KHZ_MONO)).isEmpty();

        // 2. HTTP 503
        wireMockServer.stubFor(
                post(urlEqualTo("/v1/audio/transcriptions"))
                        .willReturn(aResponse().withStatus(503).withBody("unavailable")));
        assertThat(adapter.transcribe(callId, speech, AudioFormat.PCM_16KHZ_MONO)).isEmpty();

        // 3. Malformed JSON
        wireMockServer.stubFor(
                post(urlEqualTo("/v1/audio/transcriptions"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody("{not-valid-json")));
        assertThat(adapter.transcribe(callId, speech, AudioFormat.PCM_16KHZ_MONO)).isEmpty();

        // 4. Timeout (> 250ms)
        wireMockServer.stubFor(
                post(urlEqualTo("/v1/audio/transcriptions"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withFixedDelay(600)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody("{\"text\": \"late\"}")));
        assertThat(adapter.transcribe(callId, speech, AudioFormat.PCM_16KHZ_MONO)).isEmpty();
    }

    @Test
    @DisplayName(
            "End-to-end speech-to-turn dispatch wires ConversationOrchestratorService with"
                    + " OpenAiCompatibleSttAdapter")
    void orchestratorWithLiveSttAdapter_dispatchesTranscribedTurnAsync() {
        OpenAiCompatibleSttAdapter adapter =
                createAdapter(Duration.ofSeconds(2), "", HttpClientTracingSupport.noOp());
        ConversationSessionRegistry sessionRegistry = new ConversationSessionRegistry();
        SpeechUtteranceBufferRegistry bufferRegistry =
                new SpeechUtteranceBufferRegistry(SpeechUtteranceBufferConfig.defaultConfig());
        BargeInGateRegistry bargeInGateRegistry =
                new BargeInGateRegistry(BargeInGateConfig.defaultConfig());

        OutboundAudioStreamingService outboundAudioStreamingService =
                new OutboundAudioStreamingService(
                        new NoOpTextToSpeechPort(),
                        new NoOpOutboundAudioPublisherPort(),
                        new OutboundPlaybackRegistry(),
                        new PcmFrameChunker(),
                        virtualThreadExecutor);

        ConversationOrchestratorService orchestrator =
                new ConversationOrchestratorService(
                        sessionRegistry,
                        bufferRegistry,
                        bargeInGateRegistry,
                        dialogProcessor,
                        bargeInEvaluator,
                        callControlDispatcher,
                        statePublisher,
                        syntheticInferenceDelayPort,
                        adapter,
                        virtualThreadExecutor,
                        outboundAudioStreamingService,
                        triageCoordinator);

        wireMockServer.stubFor(
                post(urlEqualTo("/v1/audio/transcriptions"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody("{\"text\": \"A8F9X2\"}")));

        CallId callId = CallId.generate();
        Instant now = Instant.parse("2026-12-06T11:00:00Z");
        ConversationSession session = orchestrator.startConversation(callId, now);
        session.completeBotTurn(now.plusMillis(100));

        when(dialogProcessor.processTurn(any(ConversationSession.class), eq("A8F9X2"), any()))
                .thenAnswer(
                        invocation -> {
                            ConversationSession s = invocation.getArgument(0);
                            s.promptPassengerDetails(1);
                            s.awaitBookingConfirmation("A8F9X2", now.plusSeconds(1));
                            return new DialogTurnResult(
                                    "I heard Alpha-8-Foxtrot-9-Xray-2. Is that correct?",
                                    s.state(),
                                    Optional.empty(),
                                    1_000L);
                        });

        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        byte[] speech = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 8000);
        byte[] silence = SyntheticAudioTestFactory.generateSilenceFrame();

        for (long seq = 0; seq < 4; seq++) {
            orchestrator.processAudioChunk(
                    new AudioChunk(
                            sessionId,
                            seq,
                            now.plusMillis(seq * 20),
                            speech,
                            AudioFormat.PCM_16KHZ_MONO));
        }
        for (long seq = 4; seq < 29; seq++) {
            orchestrator.processAudioChunk(
                    new AudioChunk(
                            sessionId,
                            seq,
                            now.plusMillis(seq * 20),
                            silence,
                            AudioFormat.PCM_16KHZ_MONO));
        }

        await().atMost(Duration.ofSeconds(3))
                .untilAsserted(
                        () -> {
                            verify(dialogProcessor).processTurn(eq(session), eq("A8F9X2"), any());
                            assertThat(session.state())
                                    .isInstanceOf(
                                            CallSessionState.AwaitingBookingConfirmation.class);
                        });
    }

    private OpenAiCompatibleSttAdapter createAdapter(
            Duration timeout, String apiKey, HttpClientTracingSupport tracingSupport) {
        SttClientProperties properties =
                new SttClientProperties(
                        SttProcessingMode.LIVE,
                        wireMockServer.baseUrl() + "/v1/audio/transcriptions",
                        "Systran/faster-whisper-small",
                        "en",
                        timeout,
                        apiKey,
                        "");
        HttpClient httpClient =
                HttpClient.newBuilder()
                        .connectTimeout(timeout)
                        .executor(virtualThreadExecutor)
                        .build();
        return new OpenAiCompatibleSttAdapter(
                httpClient,
                KafkaJsonCodecProvider.objectMapper(),
                properties,
                new PcmToWavEncoder(),
                new MultipartFormBodyBuilder(),
                tracingSupport);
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
