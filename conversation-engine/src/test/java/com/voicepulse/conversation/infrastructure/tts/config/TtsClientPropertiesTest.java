package com.voicepulse.conversation.infrastructure.tts.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

@DisplayName("TtsClientProperties & TtsClientConfiguration Tests")
class TtsClientPropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withUserConfiguration(TtsClientConfiguration.class);

    @Nested
    @DisplayName("Spring Context Binding & Virtual Thread Provisions")
    class ContextBindingTests {

        @Test
        @DisplayName("Should bind voicepulse.conversation.tts defaults from application.yml")
        void shouldBindDefaultsFromApplicationYml() {
            contextRunner.run(
                    context -> {
                        assertThat(context).hasSingleBean(TtsClientProperties.class);
                        assertThat(context).hasBean("ttsHttpClient");
                        assertThat(context).hasBean("ttsVirtualThreadExecutor");

                        TtsClientProperties props = context.getBean(TtsClientProperties.class);
                        assertThat(props.mode()).isEqualTo(TtsProcessingMode.MOCK);
                        assertThat(props.endpointUrl())
                                .isEqualTo("http://localhost:8880/v1/audio/speech");
                        assertThat(props.model()).isEqualTo("kokoro");
                        assertThat(props.voice()).isEqualTo("af_heart");
                        assertThat(props.responseFormat()).isEqualTo("pcm");
                        assertThat(props.sourceSampleRateHz()).isEqualTo(24000);
                        assertThat(props.timeout()).isEqualTo(Duration.ofSeconds(5));
                        assertThat(props.apiKey()).isEmpty();

                        ExecutorService executor =
                                context.getBean("ttsVirtualThreadExecutor", ExecutorService.class);
                        Boolean isVirtual =
                                executor.submit(() -> Thread.currentThread().isVirtual()).get();
                        assertThat(isVirtual).isTrue();
                        assertThat(context.getBean("ttsHttpClient", HttpClient.class)).isNotNull();
                    });
        }

        @Test
        @DisplayName("Should bind live TTS overrides cleanly")
        void shouldBindLiveOverrides() {
            contextRunner
                    .withPropertyValues(
                            "voicepulse.conversation.tts.mode=live",
                            "voicepulse.conversation.tts.model=tts-1",
                            "voicepulse.conversation.tts.voice=alloy",
                            "voicepulse.conversation.tts.response-format=wav",
                            "voicepulse.conversation.tts.source-sample-rate-hz=16000",
                            "voicepulse.conversation.tts.api-key=secret-tts-key")
                    .run(
                            context -> {
                                TtsClientProperties props =
                                        context.getBean(TtsClientProperties.class);
                                assertThat(props.mode()).isEqualTo(TtsProcessingMode.LIVE);
                                assertThat(props.model()).isEqualTo("tts-1");
                                assertThat(props.voice()).isEqualTo("alloy");
                                assertThat(props.responseFormat()).isEqualTo("wav");
                                assertThat(props.sourceSampleRateHz()).isEqualTo(16000);
                                assertThat(props.apiKey()).isEqualTo("secret-tts-key");
                            });
        }
    }

    @Nested
    @DisplayName("Fail-Fast Compact Constructor Validation")
    class ValidationTests {

        @Test
        @DisplayName("Should reject null mode")
        void shouldRejectNullMode() {
            Duration timeout = Duration.ofSeconds(5);
            assertThatThrownBy(
                            () ->
                                    new TtsClientProperties(
                                            null,
                                            "http://localhost:8880/v1/audio/speech",
                                            "kokoro",
                                            "af_heart",
                                            "pcm",
                                            24000,
                                            timeout,
                                            ""))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("mode");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "ftp://localhost:8880", "not-a-url", "http://", "://bad"})
        @DisplayName("Should reject invalid endpointUrl")
        void shouldRejectInvalidEndpointUrl(String invalidUrl) {
            Duration timeout = Duration.ofSeconds(5);
            assertThatThrownBy(
                            () ->
                                    new TtsClientProperties(
                                            TtsProcessingMode.LIVE,
                                            invalidUrl,
                                            "kokoro",
                                            "af_heart",
                                            "pcm",
                                            24000,
                                            timeout,
                                            ""))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("endpointUrl");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "kokoro\n"})
        @DisplayName("Should reject blank or CR/LF model, voice, or responseFormat")
        void shouldRejectBlankFields(String badValue) {
            Duration timeout = Duration.ofSeconds(5);
            assertThatThrownBy(
                            () ->
                                    new TtsClientProperties(
                                            TtsProcessingMode.LIVE,
                                            "http://localhost:8880/v1/audio/speech",
                                            badValue,
                                            "af_heart",
                                            "pcm",
                                            24000,
                                            timeout,
                                            ""))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("model");

            assertThatThrownBy(
                            () ->
                                    new TtsClientProperties(
                                            TtsProcessingMode.LIVE,
                                            "http://localhost:8880/v1/audio/speech",
                                            "kokoro",
                                            badValue,
                                            "pcm",
                                            24000,
                                            timeout,
                                            ""))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("voice");

            assertThatThrownBy(
                            () ->
                                    new TtsClientProperties(
                                            TtsProcessingMode.LIVE,
                                            "http://localhost:8880/v1/audio/speech",
                                            "kokoro",
                                            "af_heart",
                                            badValue,
                                            24000,
                                            timeout,
                                            ""))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("responseFormat");
        }

        @Test
        @DisplayName("Should reject non-positive sourceSampleRateHz and timeout")
        void shouldRejectInvalidRateAndTimeout() {
            Duration timeout = Duration.ofSeconds(5);
            assertThatThrownBy(
                            () ->
                                    new TtsClientProperties(
                                            TtsProcessingMode.LIVE,
                                            "http://localhost:8880/v1/audio/speech",
                                            "kokoro",
                                            "af_heart",
                                            "pcm",
                                            0,
                                            timeout,
                                            ""))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("sourceSampleRateHz");

            assertThatThrownBy(
                            () ->
                                    new TtsClientProperties(
                                            TtsProcessingMode.LIVE,
                                            "http://localhost:8880/v1/audio/speech",
                                            "kokoro",
                                            "af_heart",
                                            "pcm",
                                            24000,
                                            Duration.ZERO,
                                            ""))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("timeout");
        }

        @Test
        @DisplayName("Context startup should fail fast when invalid property override is provided")
        void shouldFailContextStartupOnInvalidPropertyOverride() {
            contextRunner
                    .withPropertyValues("voicepulse.conversation.tts.source-sample-rate-hz=0")
                    .run(context -> assertThat(context).hasFailed());
        }
    }
}
