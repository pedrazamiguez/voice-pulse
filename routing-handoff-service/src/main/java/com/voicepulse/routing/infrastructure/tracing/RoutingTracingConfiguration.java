package com.voicepulse.routing.infrastructure.tracing;

import com.voicepulse.routing.domain.ports.outbound.TicketPersistencePort;
import com.voicepulse.shared.infrastructure.tracing.KafkaHeadersTracePropagator;
import com.voicepulse.shared.infrastructure.tracing.TailSamplingSpanProcessor;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Configures distributed tracing, tail-sampling tagging, Kafka header propagation, and PostgreSQL
 * persistence observation for Routing & Handoff Service.
 */
@Configuration
@EnableConfigurationProperties(RoutingTracingProperties.class)
public class RoutingTracingConfiguration {

    @Bean
    @ConditionalOnProperty(
            prefix = "voicepulse.routing.tracing",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true)
    public TailSamplingSpanProcessor routingTailSamplingSpanProcessor(
            RoutingTracingProperties properties) {
        return new TailSamplingSpanProcessor(properties.slowSpanThreshold());
    }

    @Bean
    public KafkaHeadersTracePropagator routingKafkaHeadersTracePropagator(
            ObjectProvider<Tracer> tracerProvider,
            ObjectProvider<Propagator> propagatorProvider,
            RoutingTracingProperties properties) {
        Tracer tracer = tracerProvider.getIfAvailable();
        Propagator propagator = propagatorProvider.getIfAvailable();
        if (!properties.enabled() || tracer == null || propagator == null) {
            return KafkaHeadersTracePropagator.noOp();
        }
        return KafkaHeadersTracePropagator.create(tracer, propagator);
    }

    @Bean
    @Primary
    @ConditionalOnBean(TicketPersistencePort.class)
    @ConditionalOnProperty(
            prefix = "voicepulse.routing.tracing",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true)
    public TicketPersistencePort tracingTicketPersistenceDecorator(
            TicketPersistencePort delegate,
            ObjectProvider<ObservationRegistry> observationRegistryProvider) {
        ObservationRegistry registry = observationRegistryProvider.getIfAvailable();
        if (registry == null) {
            return delegate;
        }
        return new TracingTicketPersistenceDecorator(delegate, registry);
    }
}
