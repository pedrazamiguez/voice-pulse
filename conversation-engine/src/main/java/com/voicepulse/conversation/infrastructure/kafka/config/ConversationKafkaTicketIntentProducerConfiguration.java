package com.voicepulse.conversation.infrastructure.kafka.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voicepulse.shared.event.TicketFormFilledEvent;
import com.voicepulse.shared.infrastructure.kafka.serializer.KafkaJsonCodecProvider;
import com.voicepulse.shared.infrastructure.kafka.serializer.TicketFormFilledEventSerializer;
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
 * Spring Kafka producer infrastructure configuration for dispatching {@link TicketFormFilledEvent}
 * envelopes to {@code telephony.tickets.intent}.
 */
@Configuration
@EnableConfigurationProperties({
    KafkaProperties.class,
    KafkaTopicProperties.class,
    ConversationKafkaProducerProperties.class
})
@RequiredArgsConstructor
public class ConversationKafkaTicketIntentProducerConfiguration {

    private final @NonNull KafkaProperties kafkaProperties;
    private final @NonNull ConversationKafkaProducerProperties producerProperties;
    private final @NonNull ObjectProvider<ObjectMapper> objectMapperProvider;
    private final @NonNull ObjectProvider<MeterRegistry> meterRegistryProvider;
    private final @NonNull ObjectProvider<ObservationRegistry> observationRegistryProvider;

    @Bean
    public ProducerFactory<String, TicketFormFilledEvent> ticketIntentProducerFactory() {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildProducerProperties());
        props.put(ProducerConfig.ACKS_CONFIG, producerProperties.acks());
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, producerProperties.enableIdempotence());
        props.put(ProducerConfig.BATCH_SIZE_CONFIG, producerProperties.batchSize());
        props.put(ProducerConfig.LINGER_MS_CONFIG, (int) producerProperties.linger().toMillis());
        props.put(ProducerConfig.BUFFER_MEMORY_CONFIG, producerProperties.bufferMemory());
        props.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, producerProperties.compressionType());
        ObjectMapper mapper =
                objectMapperProvider.getIfAvailable(KafkaJsonCodecProvider::objectMapper);
        DefaultKafkaProducerFactory<String, TicketFormFilledEvent> factory =
                new DefaultKafkaProducerFactory<>(
                        props, new StringSerializer(), new TicketFormFilledEventSerializer(mapper));
        meterRegistryProvider.ifAvailable(
                registry -> factory.addListener(new MicrometerProducerListener<>(registry)));
        return factory;
    }

    @Bean
    public KafkaTemplate<String, TicketFormFilledEvent> ticketIntentKafkaTemplate(
            ProducerFactory<String, TicketFormFilledEvent> ticketIntentProducerFactory) {
        KafkaTemplate<String, TicketFormFilledEvent> template =
                new KafkaTemplate<>(ticketIntentProducerFactory);
        template.setObservationEnabled(true);
        observationRegistryProvider.ifAvailable(template::setObservationRegistry);
        return template;
    }
}
