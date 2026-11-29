package com.voicepulse.gateway.infrastructure.tracing;

import com.voicepulse.shared.infrastructure.tracing.KafkaHeadersTracePropagator;
import com.voicepulse.shared.infrastructure.tracing.TailSamplingSpanProcessor;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/** Configures distributed tracing, tail-sampling tagging, and WebSocket trace propagation. */
@Configuration
@EnableConfigurationProperties(GatewayTracingProperties.class)
public class GatewayTracingConfiguration {

    @Bean
    @ConditionalOnProperty(
            prefix = "voicepulse.gateway.tracing",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true)
    public TailSamplingSpanProcessor gatewayTailSamplingSpanProcessor(
            GatewayTracingProperties properties) {
        return new TailSamplingSpanProcessor(properties.slowSpanThreshold());
    }

    @Bean
    public WebSocketTraceBridge webSocketTraceBridge(
            ObjectProvider<Tracer> tracerProvider,
            ObjectProvider<Propagator> propagatorProvider,
            GatewayTracingProperties properties) {
        Tracer tracer = tracerProvider.getIfAvailable();
        Propagator propagator = propagatorProvider.getIfAvailable();
        if (!properties.enabled() || tracer == null || propagator == null) {
            return new NoOpWebSocketTraceBridge();
        }
        return new MicrometerWebSocketTraceBridge(
                tracer, propagator, properties.audioFrameSampleInterval());
    }

    @Bean
    @Primary
    public KafkaHeadersTracePropagator gatewayKafkaHeadersTracePropagator(
            ObjectProvider<Tracer> tracerProvider,
            ObjectProvider<Propagator> propagatorProvider,
            GatewayTracingProperties properties) {
        Tracer tracer = tracerProvider.getIfAvailable();
        Propagator propagator = propagatorProvider.getIfAvailable();
        if (!properties.enabled() || tracer == null || propagator == null) {
            return KafkaHeadersTracePropagator.noOp();
        }
        return KafkaHeadersTracePropagator.create(tracer, propagator);
    }
}
