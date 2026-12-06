package com.voicepulse.gateway.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.gateway.domain.ports.outbound.CallControlPublisherPort;
import com.voicepulse.gateway.infrastructure.fallback.NoOpCallControlPublisherPort;
import com.voicepulse.gateway.infrastructure.kafka.KafkaCallControlPublisher;
import java.time.Duration;
import java.util.Map;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.ProducerFactory;

@DisplayName("GatewayKafkaControlProducerConfiguration Tests")
class GatewayKafkaControlProducerConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withConfiguration(
                            AutoConfigurations.of(
                                    JacksonAutoConfiguration.class,
                                    KafkaAutoConfiguration.class,
                                    GatewayKafkaControlProducerConfiguration.class))
                    .withUserConfiguration(
                            NoOpCallControlPublisherPort.class, KafkaCallControlPublisher.class);

    @Test
    @DisplayName("Control producer beans bind acks=all and idempotence=true from application.yml")
    void whenAudioPublisherIsKafka_controlProducerBeansAreLoaded() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasSingleBean(GatewayKafkaControlProducerProperties.class);
                    GatewayKafkaControlProducerProperties props =
                            context.getBean(GatewayKafkaControlProducerProperties.class);
                    assertThat(props.acks()).isEqualTo("all");
                    assertThat(props.enableIdempotence()).isTrue();
                    assertThat(props.sendTimeout()).isEqualTo(Duration.ofSeconds(3));

                    assertThat(context).hasBean("callControlProducerFactory");
                    assertThat(context).hasBean("callControlKafkaTemplate");
                    assertThat(context).hasSingleBean(KafkaCallControlPublisher.class);
                    assertThat(context.getBean(CallControlPublisherPort.class))
                            .isInstanceOf(KafkaCallControlPublisher.class);

                    ProducerFactory<?, ?> factory =
                            context.getBean("callControlProducerFactory", ProducerFactory.class);
                    Map<String, Object> configProps = factory.getConfigurationProperties();
                    assertThat(configProps.get(ProducerConfig.ACKS_CONFIG)).isEqualTo("all");
                    assertThat(configProps.get(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG))
                            .isEqualTo(true);
                });
    }

    @Test
    @DisplayName("Loopback mode falls back to NoOpCallControlPublisherPort without Kafka producer")
    void whenAudioPublisherIsLoopback_fallsBackToNoOpPublisher() {
        contextRunner
                .withPropertyValues("voicepulse.gateway.audio-publisher=loopback")
                .run(
                        context -> {
                            assertThat(context).doesNotHaveBean("callControlProducerFactory");
                            assertThat(context).doesNotHaveBean("callControlKafkaTemplate");
                            assertThat(context).doesNotHaveBean(KafkaCallControlPublisher.class);
                            assertThat(context.getBean(CallControlPublisherPort.class))
                                    .isInstanceOf(NoOpCallControlPublisherPort.class);
                        });
    }

    @Test
    @DisplayName("Fail-fast validation rejects blank acks or non-positive sendTimeout")
    void invalidControlProducerProperties_failFast() {
        assertThatThrownBy(
                        () ->
                                new GatewayKafkaControlProducerProperties(
                                        "  ", true, Duration.ofSeconds(3)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("acks must not be blank");

        assertThatThrownBy(
                        () -> new GatewayKafkaControlProducerProperties("all", true, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sendTimeout must be positive");
    }
}
