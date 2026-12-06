package com.voicepulse.gateway.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.gateway.domain.model.BotAudioDeliveryOutcome;
import com.voicepulse.gateway.domain.ports.inbound.DeliverBotAudioUseCase;
import com.voicepulse.gateway.infrastructure.kafka.consumer.KafkaOutboundAudioConsumer;
import com.voicepulse.shared.model.CallSessionId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

@DisplayName("GatewayKafkaOutboundConsumerConfiguration Tests")
class GatewayKafkaOutboundConsumerConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withConfiguration(
                            AutoConfigurations.of(
                                    KafkaAutoConfiguration.class,
                                    GatewayKafkaOutboundConsumerConfiguration.class))
                    .withBean(
                            DeliverBotAudioUseCase.class,
                            () ->
                                    envelope ->
                                            new BotAudioDeliveryOutcome.SessionNotFound(
                                                    CallSessionId.fromCallId(envelope.callId())))
                    .withUserConfiguration(KafkaOutboundAudioConsumer.class);

    @Test
    @DisplayName(
            "Outbound consumer factory, error handler, listener container factory, and consumer"
                    + " bean are loaded")
    void outboundConsumerBeansLoaded() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasBean("outboundAudioConsumerFactory");
                    assertThat(context).hasBean("outboundAudioKafkaErrorHandler");
                    assertThat(context).hasBean("outboundAudioKafkaListenerContainerFactory");
                    assertThat(context).hasSingleBean(KafkaOutboundAudioConsumer.class);

                    GatewayKafkaProperties kafkaProps =
                            context.getBean(GatewayKafkaProperties.class);
                    assertThat(kafkaProps.outboundTopic()).isEqualTo("telephony.calls.outbound");

                    GatewayKafkaOutboundConsumerProperties consumerProps =
                            context.getBean(GatewayKafkaOutboundConsumerProperties.class);
                    assertThat(consumerProps.consumerGroup())
                            .isEqualTo("edge-gateway-outbound-workers");
                    assertThat(consumerProps.concurrency()).isEqualTo(4);
                });
    }

    @Test
    @DisplayName("GatewayKafkaOutboundConsumerProperties enforces fail-fast validation")
    void propertiesEnforceFailFastValidation() {
        assertThatThrownBy(() -> new GatewayKafkaOutboundConsumerProperties(" ", 4))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("consumerGroup must not be blank");

        assertThatThrownBy(() -> new GatewayKafkaOutboundConsumerProperties(null, 4))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("consumerGroup must not be blank");

        assertThatThrownBy(() -> new GatewayKafkaOutboundConsumerProperties("group", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("concurrency must be positive");
    }
}
