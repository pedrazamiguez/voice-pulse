package com.voicepulse.conversation.infrastructure.config;

import com.voicepulse.conversation.domain.audio.PcmFrameChunker;
import com.voicepulse.conversation.domain.audio.PcmResampler;
import com.voicepulse.conversation.domain.service.SkillGroupRoutingPolicy;
import com.voicepulse.conversation.domain.vad.BargeInEvaluator;
import com.voicepulse.conversation.domain.vad.BargeInGateConfig;
import com.voicepulse.conversation.domain.vad.VoiceActivityDetector;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration providing beans for pure domain VAD evaluators and conversational
 * intelligence services.
 */
@Configuration
@EnableConfigurationProperties(BargeInGateProperties.class)
public class ConversationApplicationConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public VoiceActivityDetector voiceActivityDetector() {
        return new VoiceActivityDetector();
    }

    @Bean
    @ConditionalOnMissingBean
    public BargeInEvaluator bargeInEvaluator(VoiceActivityDetector voiceActivityDetector) {
        return new BargeInEvaluator(voiceActivityDetector);
    }

    @Bean
    @ConditionalOnMissingBean(BargeInGateConfig.class)
    public BargeInGateConfig bargeInGateConfig(BargeInGateProperties properties) {
        return properties.toDomainConfig();
    }

    @Bean
    @ConditionalOnMissingBean
    public SkillGroupRoutingPolicy skillGroupRoutingPolicy() {
        return new SkillGroupRoutingPolicy();
    }

    @Bean
    @ConditionalOnMissingBean
    public PcmFrameChunker pcmFrameChunker() {
        return new PcmFrameChunker();
    }

    @Bean
    @ConditionalOnMissingBean
    public PcmResampler pcmResampler() {
        return new PcmResampler();
    }
}
