package com.voicepulse.conversation.infrastructure.tts;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.voicepulse.conversation.domain.audio.PcmResampler;
import com.voicepulse.conversation.infrastructure.tts.config.TtsClientProperties;
import com.voicepulse.conversation.infrastructure.tts.config.TtsProcessingMode;
import com.voicepulse.shared.infrastructure.kafka.serializer.KafkaJsonCodecProvider;
import com.voicepulse.shared.infrastructure.tracing.ContextPropagatingExecutor;
import com.voicepulse.shared.infrastructure.tracing.HttpClientTracingSupport;
import com.voicepulse.shared.infrastructure.tracing.W3cTraceConstants;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import io.micrometer.context.ContextRegistry;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import io.micrometer.tracing.test.simple.SimpleSpan;
import io.micrometer.tracing.test.simple.SimpleTracer;
import java.net.http.HttpClient;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("OpenAiCompatibleTtsAdapter WireMock Integration Tests")
class OpenAiCompatibleTtsAdapterWireMockTest {

    private WireMockServer wireMockServer;
    private ExecutorService virtualThreadExecutor;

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
            "Posts JSON /v1/audio/speech with Bearer + W3C traceparent and resamples 24 kHz PCM to"
                    + " 16 kHz Mono")
    void synthesize_24khzRawPcm_postsJsonWithHeadersAndResamples() {
        SimpleTracer tracer = new SimpleTracer();
        ContextRegistry.getInstance()
                .registerThreadLocalAccessor(
                        "simple-tracer-tts-test",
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

        OpenAiCompatibleTtsAdapter adapter =
                createAdapter(
                        Duration.ofSeconds(2), "tts-secret-key", "pcm", 24000, tracingSupport);

        // 20 ms at 24 kHz mono = 480 samples = 960 bytes -> resamples to 640 bytes at 16 kHz mono
        byte[] raw24k = new byte[960];
        raw24k[0] = 0x10;
        raw24k[1] = 0x20;
        wireMockServer.stubFor(
                post(urlEqualTo("/v1/audio/speech"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "audio/pcm")
                                        .withBody(raw24k)));

        SimpleSpan span = tracer.nextSpan().name("tts.synthesize").start();
        String expectedTraceparent =
                "00-" + span.context().traceId() + "-" + span.context().spanId() + "-01";

        byte[] result;
        try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
            result =
                    adapter.synthesize(
                            CallId.generate(),
                            "Welcome to SkyWay Airlines.",
                            AudioFormat.PCM_16KHZ_MONO);
        } finally {
            span.end();
        }

        assertThat(result).hasSize(640);

        wireMockServer.verify(
                1,
                postRequestedFor(urlEqualTo("/v1/audio/speech"))
                        .withHeader("Content-Type", equalTo("application/json"))
                        .withHeader("Authorization", equalTo("Bearer tts-secret-key"))
                        .withHeader(
                                W3cTraceConstants.TRACEPARENT_HEADER, equalTo(expectedTraceparent))
                        .withRequestBody(
                                equalToJson(
                                        """
                                        {
                                          "model": "kokoro",
                                          "input": "Welcome to SkyWay Airlines.",
                                          "voice": "af_heart",
                                          "response_format": "pcm"
                                        }
                                        """)));
    }

    @Test
    @DisplayName("Strips WAV header and converts 24 kHz WAV response to 16 kHz Mono PCM")
    void synthesize_wavResponse_stripsHeaderAndResamples() {
        OpenAiCompatibleTtsAdapter adapter =
                createAdapter(
                        Duration.ofSeconds(2), "", "wav", 24000, HttpClientTracingSupport.noOp());

        byte[] pcm24k = new byte[960];
        byte[] wav = wrapCanonicalWav(pcm24k, 24000, 1, 16);
        wireMockServer.stubFor(
                post(urlEqualTo("/v1/audio/speech"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "audio/wav")
                                        .withBody(wav)));

        byte[] result = adapter.synthesize(CallId.generate(), "Hello", AudioFormat.PCM_16KHZ_MONO);

        assertThat(result).hasSize(640);
    }

    @Test
    @DisplayName("Operates fail-open on non-2xx HTTP status, timeout, and blank text")
    void synthesize_resilienceAndBlankText_returnsEmptyWithoutThrowing() {
        OpenAiCompatibleTtsAdapter adapter =
                createAdapter(
                        Duration.ofMillis(200), "", "pcm", 24000, HttpClientTracingSupport.noOp());
        CallId callId = CallId.generate();

        assertThat(adapter.synthesize(callId, "   ", AudioFormat.PCM_16KHZ_MONO)).isEmpty();

        wireMockServer.stubFor(
                post(urlEqualTo("/v1/audio/speech"))
                        .willReturn(aResponse().withStatus(503).withBody("unavailable")));
        assertThat(adapter.synthesize(callId, "Hello", AudioFormat.PCM_16KHZ_MONO)).isEmpty();

        wireMockServer.stubFor(
                post(urlEqualTo("/v1/audio/speech"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withFixedDelay(500)
                                        .withBody(new byte[640])));
        assertThat(adapter.synthesize(callId, "Timeout", AudioFormat.PCM_16KHZ_MONO)).isEmpty();
    }

    @Test
    @DisplayName("Handles Virtual Thread interruption cleanly during in-flight HTTP synthesis")
    void synthesize_interrupted_returnsEmptyAndPreservesInterruptFlag()
            throws InterruptedException {
        OpenAiCompatibleTtsAdapter adapter =
                createAdapter(
                        Duration.ofSeconds(5), "", "pcm", 24000, HttpClientTracingSupport.noOp());
        CallId callId = CallId.generate();

        wireMockServer.stubFor(
                post(urlEqualTo("/v1/audio/speech"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withFixedDelay(3000)
                                        .withBody(new byte[640])));

        CountDownLatch finished = new CountDownLatch(1);
        AtomicBoolean interruptedFlagAfterCall = new AtomicBoolean(false);
        AtomicReference<byte[]> outputRef = new AtomicReference<>();

        Future<?> future =
                virtualThreadExecutor.submit(
                        () -> {
                            try {
                                byte[] out =
                                        adapter.synthesize(
                                                callId, "Slow reply", AudioFormat.PCM_16KHZ_MONO);
                                outputRef.set(out);
                                interruptedFlagAfterCall.set(
                                        Thread.currentThread().isInterrupted());
                            } finally {
                                finished.countDown();
                            }
                        });

        Thread.sleep(100);
        future.cancel(true);

        assertThat(finished.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(outputRef.get()).isEmpty();
        assertThat(interruptedFlagAfterCall).isTrue();
    }

    private OpenAiCompatibleTtsAdapter createAdapter(
            Duration timeout,
            String apiKey,
            String responseFormat,
            int sourceSampleRateHz,
            HttpClientTracingSupport tracingSupport) {
        TtsClientProperties properties =
                new TtsClientProperties(
                        TtsProcessingMode.LIVE,
                        wireMockServer.baseUrl() + "/v1/audio/speech",
                        "kokoro",
                        "af_heart",
                        responseFormat,
                        sourceSampleRateHz,
                        timeout,
                        apiKey);
        HttpClient httpClient =
                HttpClient.newBuilder()
                        .connectTimeout(timeout)
                        .executor(virtualThreadExecutor)
                        .build();
        return new OpenAiCompatibleTtsAdapter(
                httpClient,
                KafkaJsonCodecProvider.objectMapper(),
                properties,
                new TtsAudioNormalizer(new WavHeaderStripper(), new PcmResampler()),
                tracingSupport);
    }

    private static byte[] wrapCanonicalWav(
            byte[] pcm, int sampleRateHz, int channels, int bitsPerSample) {
        ByteBuffer buf = ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(36 + pcm.length);
        buf.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        buf.put("fmt ".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(16);
        buf.putShort((short) 1);
        buf.putShort((short) channels);
        buf.putInt(sampleRateHz);
        buf.putInt(sampleRateHz * channels * (bitsPerSample / 8));
        buf.putShort((short) (channels * (bitsPerSample / 8)));
        buf.putShort((short) bitsPerSample);
        buf.put("data".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(pcm.length);
        buf.put(pcm);
        return buf.array();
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
