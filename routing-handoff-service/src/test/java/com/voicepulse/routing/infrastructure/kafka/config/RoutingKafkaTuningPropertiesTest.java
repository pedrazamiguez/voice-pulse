package com.voicepulse.routing.infrastructure.kafka.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

@DisplayName("RoutingKafkaTuningProperties Fail-Fast & Binding Tests")
class RoutingKafkaTuningPropertiesTest {

    @EnableConfigurationProperties(RoutingKafkaTuningProperties.class)
    static class TestConfig {}

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withUserConfiguration(TestConfig.class);

    @Test
    @DisplayName("Binds tuning properties from application.yml")
    void bindsFromApplicationYml() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasSingleBean(RoutingKafkaTuningProperties.class);
                    RoutingKafkaTuningProperties props =
                            context.getBean(RoutingKafkaTuningProperties.class);
                    assertThat(props.producerBatchSize()).isEqualTo(32768);
                    assertThat(props.producerLinger()).isEqualTo(Duration.ofMillis(5));
                    assertThat(props.producerBufferMemory()).isEqualTo(33554432L);
                    assertThat(props.producerCompressionType()).isEqualTo("lz4");
                    assertThat(props.consumerMaxPollRecords()).isEqualTo(250);
                });
    }

    @Test
    @DisplayName("Rejects invalid tuning values fail-fast")
    void rejectsInvalidValues() {
        assertThatThrownBy(
                        () ->
                                new RoutingKafkaTuningProperties(
                                        0,
                                        Duration.ofMillis(5),
                                        33554432L,
                                        "lz4",
                                        250,
                                        1024,
                                        Duration.ofMillis(25)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                new RoutingKafkaTuningProperties(
                                        32768,
                                        Duration.ofMillis(-1),
                                        33554432L,
                                        "lz4",
                                        250,
                                        1024,
                                        Duration.ofMillis(25)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
