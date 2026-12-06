package com.voicepulse.conversation.infrastructure.stt.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.conversation.domain.vad.SpeechUtteranceBufferConfig;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

@DisplayName("SttClientProperties, SttBufferProperties & SttClientConfiguration Tests")
class SttClientPropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withUserConfiguration(SttClientConfiguration.class);

    @Nested
    @DisplayName("Spring Context Binding & Virtual Thread Provisions")
    class ContextBindingTests {

        @Test
        @DisplayName(
                "Should bind voicepulse.conversation.stt and buffer defaults from application.yml")
        void shouldBindDefaultsFromApplicationYml() {
            contextRunner.run(
                    context -> {
                        assertThat(context).hasSingleBean(SttClientProperties.class);
                        assertThat(context).hasSingleBean(SttBufferProperties.class);
                        assertThat(context).hasSingleBean(SpeechUtteranceBufferConfig.class);
                        assertThat(context).hasBean("sttHttpClient");
                        assertThat(context).hasBean("sttVirtualThreadExecutor");

                        SttClientProperties props = context.getBean(SttClientProperties.class);
                        assertThat(props.mode()).isEqualTo(SttProcessingMode.MOCK);
                        assertThat(props.endpointUrl())
                                .isEqualTo("http://localhost:8000/v1/audio/transcriptions");
                        assertThat(props.model()).isEqualTo("Systran/faster-whisper-small");
                        assertThat(props.language()).isEqualTo("en");
                        assertThat(props.timeout()).isEqualTo(Duration.ofSeconds(5));
                        assertThat(props.apiKey()).isEmpty();
                        assertThat(props.mockTranscript()).isEmpty();

                        SttBufferProperties bufferProps =
                                context.getBean(SttBufferProperties.class);
                        assertThat(bufferProps.minSpeechEnergyThreshold()).isEqualTo(500.0);
                        assertThat(bufferProps.minSpeechFrames()).isEqualTo(2);
                        assertThat(bufferProps.maxUtteranceDuration())
                                .isEqualTo(Duration.ofSeconds(15));
                        assertThat(bufferProps.maxInterWordSilence())
                                .isEqualTo(Duration.ofMillis(500));

                        ExecutorService executor =
                                context.getBean("sttVirtualThreadExecutor", ExecutorService.class);
                        Boolean isVirtual =
                                executor.submit(() -> Thread.currentThread().isVirtual()).get();
                        assertThat(isVirtual).isTrue();
                        assertThat(context.getBean("sttHttpClient", HttpClient.class)).isNotNull();
                    });
        }

        @Test
        @DisplayName("Should bind live STT overrides cleanly")
        void shouldBindLiveOverrides() {
            contextRunner
                    .withPropertyValues(
                            "voicepulse.conversation.stt.mode=live",
                            "voicepulse.conversation.stt.model=whisper-1",
                            "voicepulse.conversation.stt.language=es",
                            "voicepulse.conversation.stt.api-key=secret-stt-key",
                            "voicepulse.conversation.stt.buffer.max-utterance-duration=10s")
                    .run(
                            context -> {
                                SttClientProperties props =
                                        context.getBean(SttClientProperties.class);
                                assertThat(props.mode()).isEqualTo(SttProcessingMode.LIVE);
                                assertThat(props.model()).isEqualTo("whisper-1");
                                assertThat(props.language()).isEqualTo("es");
                                assertThat(props.apiKey()).isEqualTo("secret-stt-key");

                                SpeechUtteranceBufferConfig bufferConfig =
                                        context.getBean(SpeechUtteranceBufferConfig.class);
                                assertThat(bufferConfig.maxUtteranceDurationMs())
                                        .isEqualTo(10_000L);
                            });
        }
    }

    @Nested
    @DisplayName("Fail-Fast Compact Constructor Validation")
    class ValidationTests {

        @Test
        @DisplayName("Should reject null mode")
        void shouldRejectNullMode() {
            assertThatThrownBy(
                            () ->
                                    new SttClientProperties(
                                            null,
                                            "http://localhost:8000/v1/audio/transcriptions",
                                            "whisper-small",
                                            "en",
                                            Duration.ofSeconds(5),
                                            "",
                                            ""))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("mode");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "ftp://localhost:8000", "not-a-url", "http://", "://bad"})
        @DisplayName("Should reject invalid endpointUrl")
        void shouldRejectInvalidEndpointUrl(String invalidUrl) {
            assertThatThrownBy(
                            () ->
                                    new SttClientProperties(
                                            SttProcessingMode.LIVE,
                                            invalidUrl,
                                            "whisper-small",
                                            "en",
                                            Duration.ofSeconds(5),
                                            "",
                                            ""))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("endpointUrl");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        @DisplayName("Should reject blank model or language")
        void shouldRejectBlankModelOrLanguage(String blankValue) {
            assertThatThrownBy(
                            () ->
                                    new SttClientProperties(
                                            SttProcessingMode.LIVE,
                                            "http://localhost:8000/v1/audio/transcriptions",
                                            blankValue,
                                            "en",
                                            Duration.ofSeconds(5),
                                            "",
                                            ""))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("model");

            assertThatThrownBy(
                            () ->
                                    new SttClientProperties(
                                            SttProcessingMode.LIVE,
                                            "http://localhost:8000/v1/audio/transcriptions",
                                            "whisper-small",
                                            blankValue,
                                            Duration.ofSeconds(5),
                                            "",
                                            ""))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("language");
        }

        @Test
        @DisplayName("Should reject null, zero, or negative timeout")
        void shouldRejectInvalidTimeout() {
            assertThatThrownBy(
                            () ->
                                    new SttClientProperties(
                                            SttProcessingMode.LIVE,
                                            "http://localhost:8000/v1/audio/transcriptions",
                                            "whisper-small",
                                            "en",
                                            Duration.ZERO,
                                            "",
                                            ""))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("timeout");
        }

        @Test
        @DisplayName("Should reject invalid buffer thresholds and durations")
        void shouldRejectInvalidBufferProperties() {
            assertThatThrownBy(
                            () ->
                                    new SttBufferProperties(
                                            0.0, 2, Duration.ofSeconds(15), Duration.ofMillis(500)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(
                            () ->
                                    new SttBufferProperties(
                                            500.0,
                                            0,
                                            Duration.ofSeconds(15),
                                            Duration.ofMillis(500)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(
                            () -> new SttBufferProperties(500.0, 2, Duration.ZERO, Duration.ZERO))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(
                            () ->
                                    new SttBufferProperties(
                                            500.0, 2, Duration.ofSeconds(1), Duration.ofSeconds(2)))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("Context startup should fail fast when invalid property override is provided")
        void shouldFailContextStartupOnInvalidPropertyOverride() {
            contextRunner
                    .withPropertyValues("voicepulse.conversation.stt.timeout=0s")
                    .run(context -> assertThat(context).hasFailed());
        }
    }
}
