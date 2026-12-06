package com.voicepulse.conversation.infrastructure.kafka.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.conversation.domain.ports.inbound.ProgressConversationUseCase;
import com.voicepulse.conversation.domain.ports.outbound.CallControlDispatcherPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpProgressConversationUseCase;
import com.voicepulse.conversation.infrastructure.kafka.consumer.KafkaCallControlConsumer;
import com.voicepulse.conversation.infrastructure.kafka.sequence.MonotonicSequenceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

@DisplayName("ConversationKafkaControlConsumerConfiguration Tests")
class ConversationKafkaControlConsumerConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withPropertyValues("spring.kafka.admin.auto-create=false")
                    .withBean(CallControlDispatcherPort.class, () -> envelope -> {})
                    .withBean(MonotonicSequenceVerifier.class)
                    .withBean(
                            ProgressConversationUseCase.class, NoOpProgressConversationUseCase::new)
                    .withConfiguration(
                            AutoConfigurations.of(
                                    JacksonAutoConfiguration.class,
                                    KafkaAutoConfiguration.class,
                                    ConversationKafkaConsumerConfiguration.class,
                                    ConversationKafkaControlConsumerConfiguration.class))
                    .withUserConfiguration(KafkaCallControlConsumer.class);

    @Test
    @DisplayName("Control consumer beans bind from application.yml when Kafka is enabled")
    void whenKafkaEnabled_controlConsumerBeansAreLoaded() {
        contextRunner.run(
                context -> {
                    assertThat(context)
                            .hasSingleBean(ConversationKafkaControlConsumerProperties.class);
                    ConversationKafkaControlConsumerProperties props =
                            context.getBean(ConversationKafkaControlConsumerProperties.class);
                    assertThat(props.consumerGroup())
                            .isEqualTo("conversation-engine-control-workers");
                    assertThat(props.concurrency()).isEqualTo(6);
                    assertThat(props.autoOffsetReset()).isEqualTo("earliest");

                    assertThat(context).hasBean("callControlConsumerFactory");
                    assertThat(context).hasBean("callControlKafkaListenerContainerFactory");
                    assertThat(context).hasSingleBean(KafkaCallControlConsumer.class);
                });
    }

    @Test
    @DisplayName("Control consumer beans are not loaded when Kafka is disabled")
    void whenKafkaDisabled_controlConsumerBeansAreNotLoaded() {
        contextRunner
                .withPropertyValues("voicepulse.conversation.kafka.enabled=false")
                .run(
                        context -> {
                            assertThat(context).doesNotHaveBean("callControlConsumerFactory");
                            assertThat(context)
                                    .doesNotHaveBean("callControlKafkaListenerContainerFactory");
                            assertThat(context).doesNotHaveBean(KafkaCallControlConsumer.class);
                        });
    }

    @Test
    @DisplayName("Fail-fast validation rejects blank group/offset or non-positive concurrency")
    void invalidControlConsumerProperties_failFast() {
        assertThatThrownBy(
                        () -> new ConversationKafkaControlConsumerProperties("  ", 4, "earliest"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("consumerGroup must not be blank");

        assertThatThrownBy(
                        () -> new ConversationKafkaControlConsumerProperties("grp", 0, "earliest"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("concurrency must be positive");

        assertThatThrownBy(() -> new ConversationKafkaControlConsumerProperties("grp", 4, ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("autoOffsetReset must not be blank");
    }
}
