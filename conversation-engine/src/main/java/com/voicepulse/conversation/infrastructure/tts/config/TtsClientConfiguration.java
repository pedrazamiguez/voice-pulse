package com.voicepulse.conversation.infrastructure.tts.config;

import com.voicepulse.shared.infrastructure.tracing.ContextPropagatingExecutor;
import java.net.http.HttpClient;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration provisioning the Virtual Thread executor and HTTP client for Text-to-Speech
 * synthesis.
 */
@Configuration
@EnableConfigurationProperties(TtsClientProperties.class)
public class TtsClientConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(name = "ttsVirtualThreadExecutor")
    public ExecutorService ttsVirtualThreadExecutor() {
        return ContextPropagatingExecutor.wrap(Executors.newVirtualThreadPerTaskExecutor());
    }

    @Bean
    @ConditionalOnMissingBean(name = "ttsHttpClient")
    public HttpClient ttsHttpClient(
            TtsClientProperties properties, ExecutorService ttsVirtualThreadExecutor) {
        return HttpClient.newBuilder()
                .connectTimeout(properties.timeout())
                .executor(ttsVirtualThreadExecutor)
                .build();
    }
}
