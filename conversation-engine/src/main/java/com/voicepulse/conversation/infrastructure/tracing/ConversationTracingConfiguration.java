package com.voicepulse.conversation.infrastructure.tracing;

import com.voicepulse.shared.infrastructure.tracing.HttpClientTracingSupport;
import com.voicepulse.shared.infrastructure.tracing.KafkaHeadersTracePropagator;
import com.voicepulse.shared.infrastructure.tracing.TailSamplingSpanProcessor;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Configures distributed tracing, tail-sampling tagging, Kafka header propagation, and HTTP client
 * observation support for Conversation Engine.
 */
@Configuration
@EnableConfigurationProperties(ConversationTracingProperties.class)
public class ConversationTracingConfiguration {

    @Bean
    @ConditionalOnProperty(
            prefix = "voicepulse.conversation.tracing",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true)
    public TailSamplingSpanProcessor conversationTailSamplingSpanProcessor(
            ConversationTracingProperties properties) {
        return new TailSamplingSpanProcessor(properties.slowSpanThreshold());
    }

    @Bean
    @Primary
    public HttpClientTracingSupport httpClientTracingSupport(
            ObjectProvider<ObservationRegistry> observationRegistryProvider,
            ObjectProvider<Tracer> tracerProvider,
            ObjectProvider<Propagator> propagatorProvider,
            ConversationTracingProperties properties) {
        ObservationRegistry registry = observationRegistryProvider.getIfAvailable();
        Tracer tracer = tracerProvider.getIfAvailable();
        Propagator propagator = propagatorProvider.getIfAvailable();
        if (!properties.enabled() || registry == null || tracer == null || propagator == null) {
            return HttpClientTracingSupport.noOp();
        }
        return HttpClientTracingSupport.create(registry, tracer, propagator);
    }

    @Bean
    public KafkaHeadersTracePropagator kafkaHeadersTracePropagator(
            ObjectProvider<Tracer> tracerProvider,
            ObjectProvider<Propagator> propagatorProvider,
            ConversationTracingProperties properties) {
        Tracer tracer = tracerProvider.getIfAvailable();
        Propagator propagator = propagatorProvider.getIfAvailable();
        if (!properties.enabled() || tracer == null || propagator == null) {
            return KafkaHeadersTracePropagator.noOp();
        }
        return KafkaHeadersTracePropagator.create(tracer, propagator);
    }
}
