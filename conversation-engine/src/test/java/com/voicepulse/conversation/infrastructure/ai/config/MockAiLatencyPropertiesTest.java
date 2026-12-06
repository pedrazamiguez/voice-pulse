package com.voicepulse.conversation.infrastructure.ai.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

@DisplayName("MockAiLatencyProperties Tests")
class MockAiLatencyPropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(TestConfig.class);

    @Test
    @DisplayName("Binds defaults cleanly from application.yml (0ms, 0ms, false)")
    void bindsDefaultsFromApplicationYml() {
        contextRunner
                .withPropertyValues(
                        "voicepulse.conversation.ai.mock.min-latency=0ms",
                        "voicepulse.conversation.ai.mock.max-latency=0ms",
                        "voicepulse.conversation.ai.mock.trigger-on-vad-turn-boundary=false")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(MockAiLatencyProperties.class);
                            MockAiLatencyProperties props =
                                    context.getBean(MockAiLatencyProperties.class);
                            assertThat(props.minLatency()).isEqualTo(Duration.ZERO);
                            assertThat(props.maxLatency()).isEqualTo(Duration.ZERO);
                            assertThat(props.triggerOnVadTurnBoundary()).isFalse();
                        });
    }

    @Test
    @DisplayName("Fails fast on negative durations or maxLatency < minLatency")
    void failsFastOnInvalidLatencies() {
        assertThatThrownBy(
                        () ->
                                new MockAiLatencyProperties(
                                        Duration.ofMillis(-1), Duration.ofMillis(10), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("minLatency");

        assertThatThrownBy(
                        () ->
                                new MockAiLatencyProperties(
                                        Duration.ZERO, Duration.ofMillis(-5), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxLatency");

        assertThatThrownBy(
                        () ->
                                new MockAiLatencyProperties(
                                        Duration.ofMillis(200), Duration.ofMillis(100), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxLatency");
    }

    @Configuration
    @EnableConfigurationProperties(MockAiLatencyProperties.class)
    static class TestConfig {}
}
