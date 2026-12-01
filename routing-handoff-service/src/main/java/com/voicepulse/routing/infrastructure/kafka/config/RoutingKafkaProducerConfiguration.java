package com.voicepulse.routing.infrastructure.kafka.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voicepulse.routing.infrastructure.config.RoutingProperties;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.infrastructure.kafka.serializer.CallControlEnvelopeSerializer;
import com.voicepulse.shared.infrastructure.kafka.serializer.KafkaJsonCodecProvider;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import java.util.HashMap;
import java.util.Map;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.MicrometerProducerListener;
import org.springframework.kafka.core.ProducerFactory;

/**
 * Spring Kafka idempotent producer infrastructure configuration for publishing {@link
 * CallControlEnvelope} reroute signals to {@code telephony.calls.control}.
 */
@Configuration
@EnableConfigurationProperties({
    RoutingKafkaProperties.class,
    RoutingKafkaTuningProperties.class,
    RoutingProperties.class,
    KafkaProperties.class
})
@ConditionalOnProperty(
        prefix = "voicepulse.routing.kafka",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
@RequiredArgsConstructor
public class RoutingKafkaProducerConfiguration {

    private final @NonNull KafkaProperties kafkaProperties;
    private final @NonNull RoutingKafkaTuningProperties tuningProperties;
    private final @NonNull ObjectProvider<ObjectMapper> objectMapperProvider;
    private final @NonNull ObjectProvider<MeterRegistry> meterRegistryProvider;
    private final @NonNull ObjectProvider<ObservationRegistry> observationRegistryProvider;

    @Bean
    public ProducerFactory<String, CallControlEnvelope> routingCallControlProducerFactory() {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildProducerProperties());
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        props.put(ProducerConfig.BATCH_SIZE_CONFIG, tuningProperties.producerBatchSize());
        props.put(
                ProducerConfig.LINGER_MS_CONFIG,
                (int) tuningProperties.producerLinger().toMillis());
        props.put(ProducerConfig.BUFFER_MEMORY_CONFIG, tuningProperties.producerBufferMemory());
        props.put(
                ProducerConfig.COMPRESSION_TYPE_CONFIG, tuningProperties.producerCompressionType());
        ObjectMapper mapper =
                objectMapperProvider.getIfAvailable(KafkaJsonCodecProvider::objectMapper);
        DefaultKafkaProducerFactory<String, CallControlEnvelope> factory =
                new DefaultKafkaProducerFactory<>(
                        props, new StringSerializer(), new CallControlEnvelopeSerializer(mapper));
        meterRegistryProvider.ifAvailable(
                registry -> factory.addListener(new MicrometerProducerListener<>(registry)));
        return factory;
    }

    @Bean
    public KafkaTemplate<String, CallControlEnvelope> routingCallControlKafkaTemplate(
            ProducerFactory<String, CallControlEnvelope> routingCallControlProducerFactory) {
        KafkaTemplate<String, CallControlEnvelope> template =
                new KafkaTemplate<>(routingCallControlProducerFactory);
        template.setObservationEnabled(true);
        observationRegistryProvider.ifAvailable(template::setObservationRegistry);
        return template;
    }
}
