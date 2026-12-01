package com.voicepulse.conversation.infrastructure.kafka.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.infrastructure.kafka.serializer.CallControlEnvelopeSerializer;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import java.util.HashMap;
import java.util.Map;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.MicrometerProducerListener;
import org.springframework.kafka.core.ProducerFactory;

/**
 * Spring Kafka producer infrastructure configuration for dispatching {@link CallControlEnvelope}
 * signaling messages to {@code telephony.calls.control}.
 */
@Configuration
@EnableConfigurationProperties({
    KafkaProperties.class,
    KafkaTopicProperties.class,
    ConversationKafkaProducerProperties.class
})
@RequiredArgsConstructor
public class ConversationKafkaControlProducerConfiguration {

    private final @NonNull KafkaProperties kafkaProperties;
    private final @NonNull ConversationKafkaProducerProperties producerProperties;
    private final @NonNull ObjectMapper objectMapper;
    private final @NonNull ObjectProvider<MeterRegistry> meterRegistryProvider;
    private final @NonNull ObjectProvider<ObservationRegistry> observationRegistryProvider;

    @Bean
    public ProducerFactory<String, CallControlEnvelope> callControlProducerFactory() {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildProducerProperties());
        props.put(ProducerConfig.ACKS_CONFIG, producerProperties.acks());
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, producerProperties.enableIdempotence());
        props.put(ProducerConfig.BATCH_SIZE_CONFIG, producerProperties.batchSize());
        props.put(ProducerConfig.LINGER_MS_CONFIG, (int) producerProperties.linger().toMillis());
        props.put(ProducerConfig.BUFFER_MEMORY_CONFIG, producerProperties.bufferMemory());
        props.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, producerProperties.compressionType());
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
}
