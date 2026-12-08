package com.voicepulse.conversation.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.conversation.application.audio.OutboundAudioStreamingService;
import com.voicepulse.conversation.application.audio.OutboundPlaybackRegistry;
import com.voicepulse.conversation.application.dialog.ConversationResponseGenerator;
import com.voicepulse.conversation.application.dialog.DisruptionTriageCoordinator;
import com.voicepulse.conversation.application.dialog.MockLlmConversationProcessor;
import com.voicepulse.conversation.application.registry.BargeInGateRegistry;
import com.voicepulse.conversation.application.registry.ConversationSessionRegistry;
import com.voicepulse.conversation.application.registry.SpeechUtteranceBufferRegistry;
import com.voicepulse.conversation.application.service.ConversationOrchestratorService;
import com.voicepulse.conversation.domain.ports.inbound.ProcessAudioChunkUseCase;
import com.voicepulse.conversation.domain.ports.inbound.ProgressConversationUseCase;
import com.voicepulse.conversation.domain.ports.outbound.ConversationDialogProcessorPort;
import com.voicepulse.conversation.domain.ports.outbound.SpeechToTextPort;
import com.voicepulse.conversation.domain.ports.outbound.TextToSpeechPort;
import com.voicepulse.conversation.domain.service.SkillGroupRoutingPolicy;
import com.voicepulse.conversation.domain.vad.BargeInGateConfig;
import com.voicepulse.conversation.infrastructure.ai.LiveLlmConversationProcessor;
import com.voicepulse.conversation.infrastructure.ai.LlmPromptBuilder;
import com.voicepulse.conversation.infrastructure.ai.LlmToolCallDispatcher;
import com.voicepulse.conversation.infrastructure.ai.OpenAiCompatibleChatClient;
import com.voicepulse.conversation.infrastructure.ai.config.AiInferenceConfiguration;
import com.voicepulse.conversation.infrastructure.fallback.NoOpCallControlDispatcherPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpConversationDialogProcessorPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpConversationStatePublisherPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpCustomerLookupPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpDisruptionTicketPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpOperatorRoutingPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpOutboundAudioPublisherPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpProcessAudioChunkUseCase;
import com.voicepulse.conversation.infrastructure.fallback.NoOpProgressConversationUseCase;
import com.voicepulse.conversation.infrastructure.fallback.NoOpSpeechToTextPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpSyntheticInferenceDelayPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpTextToSpeechPort;
import com.voicepulse.conversation.infrastructure.fallback.NoOpTicketIntentPublisherPort;
import com.voicepulse.conversation.infrastructure.stt.MockSttAdapter;
import com.voicepulse.conversation.infrastructure.stt.MultipartFormBodyBuilder;
import com.voicepulse.conversation.infrastructure.stt.OpenAiCompatibleSttAdapter;
import com.voicepulse.conversation.infrastructure.stt.PcmToWavEncoder;
import com.voicepulse.conversation.infrastructure.stt.config.SttClientConfiguration;
import com.voicepulse.conversation.infrastructure.tts.MockTtsAdapter;
import com.voicepulse.conversation.infrastructure.tts.OpenAiCompatibleTtsAdapter;
import com.voicepulse.conversation.infrastructure.tts.TtsAudioNormalizer;
import com.voicepulse.conversation.infrastructure.tts.WavHeaderStripper;
import com.voicepulse.conversation.infrastructure.tts.config.TtsClientConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

@DisplayName("ConversationApplicationConfiguration & Spring Context Tests")
class ConversationApplicationConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withUserConfiguration(
                            ConversationApplicationConfiguration.class,
                            AiInferenceConfiguration.class,
                            SttClientConfiguration.class,
                            TtsClientConfiguration.class,
                            ConversationSessionRegistry.class,
                            SpeechUtteranceBufferRegistry.class,
                            BargeInGateRegistry.class,
                            OutboundPlaybackRegistry.class,
                            OutboundAudioStreamingService.class,
                            ConversationResponseGenerator.class,
                            DisruptionTriageCoordinator.class,
                            MockLlmConversationProcessor.class,
                            LlmPromptBuilder.class,
                            OpenAiCompatibleChatClient.class,
                            LlmToolCallDispatcher.class,
                            LiveLlmConversationProcessor.class,
                            PcmToWavEncoder.class,
                            MultipartFormBodyBuilder.class,
                            MockSttAdapter.class,
                            OpenAiCompatibleSttAdapter.class,
                            WavHeaderStripper.class,
                            TtsAudioNormalizer.class,
                            MockTtsAdapter.class,
                            OpenAiCompatibleTtsAdapter.class,
                            ConversationOrchestratorService.class,
                            NoOpProcessAudioChunkUseCase.class,
                            NoOpProgressConversationUseCase.class,
                            NoOpCallControlDispatcherPort.class,
                            NoOpConversationStatePublisherPort.class,
                            NoOpCustomerLookupPort.class,
                            NoOpDisruptionTicketPort.class,
                            NoOpOperatorRoutingPort.class,
                            NoOpOutboundAudioPublisherPort.class,
                            NoOpTicketIntentPublisherPort.class,
                            NoOpConversationDialogProcessorPort.class,
                            NoOpSpeechToTextPort.class,
                            NoOpSyntheticInferenceDelayPort.class,
                            NoOpTextToSpeechPort.class);

    @Test
    @DisplayName(
            "ConversationOrchestratorService cleanly supersedes NoOpProcessAudioChunkUseCase"
                    + " fallback bean")
    void processAudioChunkUseCase_supersedesFallback() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasSingleBean(ConversationOrchestratorService.class);
                    assertThat(context).hasBean("noOpProcessAudioChunkUseCase");

                    ProcessAudioChunkUseCase audioUseCase =
                            context.getBean(ProcessAudioChunkUseCase.class);
                    assertThat(audioUseCase)
                            .isInstanceOf(ConversationOrchestratorService.class)
                            .isNotInstanceOf(NoOpProcessAudioChunkUseCase.class);
                });
    }

    @Test
    @DisplayName(
            "ConversationOrchestratorService cleanly supersedes NoOpProgressConversationUseCase"
                    + " fallback bean")
    void progressConversationUseCase_supersedesFallback() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasSingleBean(ConversationOrchestratorService.class);
                    assertThat(context).hasBean("noOpProgressConversationUseCase");

                    ProgressConversationUseCase progressUseCase =
                            context.getBean(ProgressConversationUseCase.class);
                    assertThat(progressUseCase)
                            .isInstanceOf(ConversationOrchestratorService.class)
                            .isNotInstanceOf(NoOpProgressConversationUseCase.class);
                });
    }

    @Test
    @DisplayName("Default mock AI mode activates MockLlmConversationProcessor")
    void applicationBeans_defaultMockModeSelectsMockProcessor() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasSingleBean(ConversationSessionRegistry.class);
                    assertThat(context).hasSingleBean(BargeInGateProperties.class);
                    assertThat(context).hasSingleBean(BargeInGateConfig.class);
                    assertThat(context).hasSingleBean(BargeInGateRegistry.class);
                    assertThat(context).hasSingleBean(ConversationResponseGenerator.class);
                    assertThat(context).hasSingleBean(DisruptionTriageCoordinator.class);
                    assertThat(context).hasSingleBean(MockLlmConversationProcessor.class);
                    assertThat(context).doesNotHaveBean(LiveLlmConversationProcessor.class);
                    assertThat(context).hasSingleBean(ConversationOrchestratorService.class);
                    assertThat(context).hasSingleBean(SkillGroupRoutingPolicy.class);

                    ConversationDialogProcessorPort port =
                            context.getBean(ConversationDialogProcessorPort.class);
                    assertThat(port)
                            .isInstanceOf(MockLlmConversationProcessor.class)
                            .isNotInstanceOf(NoOpConversationDialogProcessorPort.class);
                });
    }

    @Test
    @DisplayName("Live AI mode activates LiveLlmConversationProcessor and disables mock processor")
    void applicationBeans_liveModeSelectsLiveProcessor() {
        contextRunner
                .withPropertyValues("voicepulse.conversation.ai.mode=live")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(LiveLlmConversationProcessor.class);
                            assertThat(context).doesNotHaveBean(MockLlmConversationProcessor.class);

                            ConversationDialogProcessorPort port =
                                    context.getBean(ConversationDialogProcessorPort.class);
                            assertThat(port)
                                    .isInstanceOf(LiveLlmConversationProcessor.class)
                                    .isNotInstanceOf(NoOpConversationDialogProcessorPort.class);
                        });
    }

    @Test
    @DisplayName(
            "Default mock STT mode activates MockSttAdapter and supersedes NoOpSpeechToTextPort")
    void applicationBeans_defaultMockSttModeSelectsMockAdapter() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasSingleBean(SpeechUtteranceBufferRegistry.class);
                    assertThat(context).hasSingleBean(MockSttAdapter.class);
                    assertThat(context).doesNotHaveBean(OpenAiCompatibleSttAdapter.class);

                    SpeechToTextPort sttPort = context.getBean(SpeechToTextPort.class);
                    assertThat(sttPort)
                            .isInstanceOf(MockSttAdapter.class)
                            .isNotInstanceOf(NoOpSpeechToTextPort.class);
                });
    }

    @Test
    @DisplayName("Live STT mode activates OpenAiCompatibleSttAdapter and disables MockSttAdapter")
    void applicationBeans_liveSttModeSelectsLiveAdapter() {
        contextRunner
                .withPropertyValues("voicepulse.conversation.stt.mode=live")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(OpenAiCompatibleSttAdapter.class);
                            assertThat(context).doesNotHaveBean(MockSttAdapter.class);

                            SpeechToTextPort sttPort = context.getBean(SpeechToTextPort.class);
                            assertThat(sttPort)
                                    .isInstanceOf(OpenAiCompatibleSttAdapter.class)
                                    .isNotInstanceOf(NoOpSpeechToTextPort.class);
                        });
    }

    @Test
    @DisplayName(
            "Default mock TTS mode activates MockTtsAdapter and supersedes NoOpTextToSpeechPort")
    void applicationBeans_defaultMockTtsModeSelectsMockAdapter() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasSingleBean(OutboundPlaybackRegistry.class);
                    assertThat(context).hasSingleBean(OutboundAudioStreamingService.class);
                    assertThat(context).hasSingleBean(MockTtsAdapter.class);
                    assertThat(context).doesNotHaveBean(OpenAiCompatibleTtsAdapter.class);

                    TextToSpeechPort ttsPort = context.getBean(TextToSpeechPort.class);
                    assertThat(ttsPort)
                            .isInstanceOf(MockTtsAdapter.class)
                            .isNotInstanceOf(NoOpTextToSpeechPort.class);
                });
    }

    @Test
    @DisplayName("Live TTS mode activates OpenAiCompatibleTtsAdapter and disables MockTtsAdapter")
    void applicationBeans_liveTtsModeSelectsLiveAdapter() {
        contextRunner
                .withPropertyValues("voicepulse.conversation.tts.mode=live")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(OpenAiCompatibleTtsAdapter.class);
                            assertThat(context).doesNotHaveBean(MockTtsAdapter.class);

                            TextToSpeechPort ttsPort = context.getBean(TextToSpeechPort.class);
                            assertThat(ttsPort)
                                    .isInstanceOf(OpenAiCompatibleTtsAdapter.class)
                                    .isNotInstanceOf(NoOpTextToSpeechPort.class);
                        });
    }
}
