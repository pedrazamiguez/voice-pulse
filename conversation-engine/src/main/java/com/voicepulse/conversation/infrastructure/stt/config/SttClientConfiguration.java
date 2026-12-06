package com.voicepulse.conversation.infrastructure.stt.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voicepulse.conversation.domain.vad.SpeechUtteranceBufferConfig;
import com.voicepulse.shared.infrastructure.kafka.serializer.KafkaJsonCodecProvider;
import com.voicepulse.shared.infrastructure.tracing.ContextPropagatingExecutor;
import com.voicepulse.shared.infrastructure.tracing.HttpClientTracingSupport;
import java.net.http.HttpClient;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Fallback;

/**
 * Spring configuration provisioning the Virtual Thread executor, HTTP client, and utterance buffer
 * configuration for Speech-to-Text transcription.
 */
@Configuration
@EnableConfigurationProperties({SttClientProperties.class, SttBufferProperties.class})
public class SttClientConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(name = "sttVirtualThreadExecutor")
    public ExecutorService sttVirtualThreadExecutor() {
        return ContextPropagatingExecutor.wrap(Executors.newVirtualThreadPerTaskExecutor());
    }

    @Bean
    @ConditionalOnMissingBean(name = "sttHttpClient")
    public HttpClient sttHttpClient(
            SttClientProperties properties, ExecutorService sttVirtualThreadExecutor) {
        return HttpClient.newBuilder()
                .connectTimeout(properties.timeout())
                .executor(sttVirtualThreadExecutor)
                .build();
    }

    @Bean
    @ConditionalOnMissingBean(SpeechUtteranceBufferConfig.class)
    public SpeechUtteranceBufferConfig speechUtteranceBufferConfig(
            SttBufferProperties bufferProperties) {
        return bufferProperties.toDomainConfig();
    }

    @Bean
    @ConditionalOnMissingBean
    public ObjectMapper objectMapper() {
        return KafkaJsonCodecProvider.objectMapper();
    }

    @Bean
    @Fallback
    @ConditionalOnMissingBean(HttpClientTracingSupport.class)
    public HttpClientTracingSupport noOpHttpClientTracingSupport() {
        return HttpClientTracingSupport.noOp();
    }
}
