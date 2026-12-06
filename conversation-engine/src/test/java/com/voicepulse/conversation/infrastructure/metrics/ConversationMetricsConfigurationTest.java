package com.voicepulse.conversation.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.conversation.application.dialog.ConversationResponseGenerator;
import com.voicepulse.conversation.application.dialog.DisruptionTriageCoordinator;
import com.voicepulse.conversation.application.dialog.MockLlmConversationProcessor;
import com.voicepulse.conversation.domain.ports.outbound.CallControlDispatcherPort;
import com.voicepulse.conversation.domain.ports.outbound.ConversationDialogProcessorPort;
import com.voicepulse.conversation.infrastructure.ai.LiveLlmConversationProcessor;
import com.voicepulse.conversation.infrastructure.ai.LlmPromptBuilder;
import com.voicepulse.conversation.infrastructure.ai.LlmToolCallDispatcher;
import com.voicepulse.conversation.infrastructure.ai.OpenAiCompatibleChatClient;
import com.voicepulse.conversation.infrastructure.ai.config.AiInferenceConfiguration;
import com.voicepulse.conversation.infrastructure.config.ConversationApplicationConfiguration;
import com.voicepulse.conversation.infrastructure.fallback.NoOpCallControlDispatcherPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpCustomerLookupPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpDisruptionTicketPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpOperatorRoutingPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpSyntheticInferenceDelayPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpTicketIntentPublisherPort;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

@DisplayName("ConversationMetricsConfiguration ApplicationContextRunner Tests")
class ConversationMetricsConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                    .withUserConfiguration(
                            ConversationApplicationConfiguration.class,
                            AiInferenceConfiguration.class,
                            ConversationMetricsConfiguration.class,
                            ConversationResponseGenerator.class,
                            DisruptionTriageCoordinator.class,
                            MockLlmConversationProcessor.class,
                            LlmPromptBuilder.class,
                            OpenAiCompatibleChatClient.class,
                            LlmToolCallDispatcher.class,
                            LiveLlmConversationProcessor.class,
                            NoOpCallControlDispatcherPort.class,
                            NoOpCustomerLookupPort.class,
                            NoOpDisruptionTicketPort.class,
                            NoOpOperatorRoutingPort.class,
                            NoOpTicketIntentPublisherPort.class,
                            NoOpSyntheticInferenceDelayPort.class);

    @Test
    @DisplayName(
            "Mock AI mode wires MeteringConversationDialogDecorator around"
                    + " MockLlmConversationProcessor")
    void mockMode_wiresMeteringDecorator() {
        contextRunner
                .withPropertyValues("voicepulse.conversation.ai.mode=mock")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(MockLlmConversationProcessor.class);
                            assertThat(context.getBean(ConversationDialogProcessorPort.class))
                                    .isInstanceOf(MeteringConversationDialogDecorator.class);
                            assertThat(context.getBean(CallControlDispatcherPort.class))
                                    .isInstanceOf(MeteringCallControlDispatcherDecorator.class);
                        });
    }

    @Test
    @DisplayName(
            "Live AI mode wires MeteringConversationDialogDecorator around"
                    + " LiveLlmConversationProcessor")
    void liveMode_wiresMeteringDecorator() {
        contextRunner
                .withPropertyValues("voicepulse.conversation.ai.mode=live")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(LiveLlmConversationProcessor.class);
                            assertThat(context.getBean(ConversationDialogProcessorPort.class))
                                    .isInstanceOf(MeteringConversationDialogDecorator.class);
                            assertThat(context.getBean(CallControlDispatcherPort.class))
                                    .isInstanceOf(MeteringCallControlDispatcherDecorator.class);
                        });
    }
}
