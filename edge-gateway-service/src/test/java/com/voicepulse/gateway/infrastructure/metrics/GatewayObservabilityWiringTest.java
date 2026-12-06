package com.voicepulse.gateway.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.voicepulse.gateway.domain.ports.outbound.AudioFramePublisherPort;
import com.voicepulse.gateway.domain.ports.outbound.AudioPlaybackControlPort;
import com.voicepulse.gateway.domain.ports.outbound.CallControlPublisherPort;
import com.voicepulse.gateway.domain.ports.outbound.OperatorAudioBridgePort;
import com.voicepulse.gateway.infrastructure.config.GatewayDomainConfiguration;
import com.voicepulse.gateway.infrastructure.config.GatewayKafkaConfiguration;
import com.voicepulse.gateway.infrastructure.echo.LoopbackAudioEchoAdapter;
import com.voicepulse.gateway.infrastructure.kafka.KafkaAudioFrameDispatcher;
import com.voicepulse.gateway.infrastructure.kafka.KafkaAudioFramePublisher;
import com.voicepulse.gateway.infrastructure.kafka.KafkaPublisherMetricsTracker;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

@DisplayName("GatewayObservabilityWiring ApplicationContextRunner Tests")
class GatewayObservabilityWiringTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withConfiguration(
                            AutoConfigurations.of(
                                    KafkaAutoConfiguration.class,
                                    GatewayKafkaConfiguration.class,
                                    GatewayDomainConfiguration.class))
                    .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                    .withBean(
                            OperatorAudioBridgePort.class,
                            () -> mock(OperatorAudioBridgePort.class))
                    .withBean(
                            CallControlPublisherPort.class,
                            () -> mock(CallControlPublisherPort.class))
                    .withUserConfiguration(
                            KafkaPublisherMetricsTracker.class,
                            KafkaAudioFrameDispatcher.class,
                            KafkaAudioFramePublisher.class);

    @Test
    @DisplayName("Kafka mode preserves KafkaAudioFramePublisher and injects primary decorator")
    void kafkaMode_wiresMeteringDecoratorAsPrimary() {
        contextRunner
                .withPropertyValues("voicepulse.gateway.audio-publisher=kafka")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(KafkaAudioFramePublisher.class);
                            assertThat(context).doesNotHaveBean(LoopbackAudioEchoAdapter.class);
                            assertThat(context.getBean(AudioFramePublisherPort.class))
                                    .isInstanceOf(MeteringAudioPublisherDecorator.class);
                            assertThat(context.getBean(AudioPlaybackControlPort.class))
                                    .isInstanceOf(MeteringAudioPlaybackControlDecorator.class);
                        });
    }

    @Test
    @DisplayName("Loopback mode preserves LoopbackAudioEchoAdapter and injects primary decorator")
    void loopbackMode_wiresMeteringDecoratorAsPrimary() {
        contextRunner
                .withPropertyValues("voicepulse.gateway.audio-publisher=loopback")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(LoopbackAudioEchoAdapter.class);
                            assertThat(context).doesNotHaveBean(KafkaAudioFramePublisher.class);
                            assertThat(context.getBean(AudioFramePublisherPort.class))
                                    .isInstanceOf(MeteringAudioPublisherDecorator.class);
                            assertThat(context.getBean(AudioPlaybackControlPort.class))
                                    .isInstanceOf(MeteringAudioPlaybackControlDecorator.class);
                        });
    }
}
