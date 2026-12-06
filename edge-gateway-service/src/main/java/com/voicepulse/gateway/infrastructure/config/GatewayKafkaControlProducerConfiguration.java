package com.voicepulse.gateway.infrastructure.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.infrastructure.kafka.serializer.CallControlEnvelopeSerializer;
import com.voicepulse.shared.infrastructure.tracing.KafkaHeadersTracePropagator;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import java.util.HashMap;
import java.util.Map;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Fallback;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.MicrometerProducerListener;
import org.springframework.kafka.core.ProducerFactory;

/**
 * Spring Kafka producer configuration for publishing {@link CallControlEnvelope} lifecycle events
 * ({@code CallStarted}, {@code CallTerminated}) to {@code telephony.calls.control}.
 */
@Configuration
@EnableConfigurationProperties({
    GatewayKafkaProperties.class,
    GatewayKafkaControlProducerProperties.class,
    KafkaProperties.class
})
@ConditionalOnProperty(
        prefix = "voicepulse.gateway",
        name = "audio-publisher",
        havingValue = "kafka",
        matchIfMissing = true)
@RequiredArgsConstructor
public class GatewayKafkaControlProducerConfiguration {

    private final @NonNull KafkaProperties kafkaProperties;
    private final @NonNull GatewayKafkaControlProducerProperties controlProducerProperties;
    private final @NonNull ObjectMapper objectMapper;
    private final @NonNull ObjectProvider<MeterRegistry> meterRegistryProvider;
    private final @NonNull ObjectProvider<ObservationRegistry> observationRegistryProvider;

    @Bean
    public ProducerFactory<String, CallControlEnvelope> callControlProducerFactory() {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildProducerProperties());
        props.put(ProducerConfig.ACKS_CONFIG, controlProducerProperties.acks());
        props.put(
                ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG,
                controlProducerProperties.enableIdempotence());
        DefaultKafkaProducerFactory<String, CallControlEnvelope> factory =
                new DefaultKafkaProducerFactory<>(
                        props,
                        new StringSerializer(),
                        new CallControlEnvelopeSerializer(objectMapper));
        meterRegistryProvider.ifAvailable(
                registry -> factory.addListener(new MicrometerProducerListener<>(registry)));
        return factory;
    }

    @Bean
    public KafkaTemplate<String, CallControlEnvelope> callControlKafkaTemplate(
            ProducerFactory<String, CallControlEnvelope> callControlProducerFactory) {
        KafkaTemplate<String, CallControlEnvelope> template =
                new KafkaTemplate<>(callControlProducerFactory);
        template.setObservationEnabled(true);
        observationRegistryProvider.ifAvailable(template::setObservationRegistry);
        return template;
    }

    @Bean
    @Fallback
    @ConditionalOnMissingBean(KafkaHeadersTracePropagator.class)
    public KafkaHeadersTracePropagator noOpGatewayControlKafkaHeadersTracePropagator() {
        return KafkaHeadersTracePropagator.noOp();
    }
}
