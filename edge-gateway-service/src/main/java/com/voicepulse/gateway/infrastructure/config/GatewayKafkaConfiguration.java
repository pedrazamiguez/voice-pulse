package com.voicepulse.gateway.infrastructure.config;

import com.voicepulse.gateway.infrastructure.fallback.NoOpKafkaAckCallback;
import com.voicepulse.gateway.infrastructure.kafka.KafkaAckCallback;
import com.voicepulse.shared.event.AudioChunkEnvelope;
import com.voicepulse.shared.infrastructure.kafka.serializer.AudioChunkEnvelopeSerializer;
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
 * Spring configuration providing typed Kafka producer infrastructure for streaming {@link
 * AudioChunkEnvelope} messages.
 */
@Configuration
@EnableConfigurationProperties({GatewayKafkaProperties.class, KafkaProperties.class})
@ConditionalOnProperty(
        prefix = "voicepulse.gateway",
        name = "audio-publisher",
        havingValue = "kafka",
        matchIfMissing = true)
@RequiredArgsConstructor
public class GatewayKafkaConfiguration {

    private final @NonNull KafkaProperties kafkaProperties;
    private final @NonNull GatewayKafkaProperties gatewayKafkaProperties;
    private final @NonNull ObjectProvider<MeterRegistry> meterRegistryProvider;
    private final @NonNull ObjectProvider<ObservationRegistry> observationRegistryProvider;

    @Bean
    public ProducerFactory<String, AudioChunkEnvelope> audioChunkProducerFactory() {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildProducerProperties());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, AudioChunkEnvelopeSerializer.class);
        props.put(ProducerConfig.BUFFER_MEMORY_CONFIG, gatewayKafkaProperties.bufferMemory());
        props.put(
                ProducerConfig.MAX_BLOCK_MS_CONFIG,
                (int) gatewayKafkaProperties.maxBlockTimeout().toMillis());
        props.put(ProducerConfig.BATCH_SIZE_CONFIG, gatewayKafkaProperties.batchSize());
        props.put(
                ProducerConfig.LINGER_MS_CONFIG, (int) gatewayKafkaProperties.linger().toMillis());
        props.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, gatewayKafkaProperties.compressionType());
        props.put(ProducerConfig.ACKS_CONFIG, gatewayKafkaProperties.acks());
        DefaultKafkaProducerFactory<String, AudioChunkEnvelope> factory =
                new DefaultKafkaProducerFactory<>(props);
        meterRegistryProvider.ifAvailable(
                registry -> factory.addListener(new MicrometerProducerListener<>(registry)));
        return factory;
    }

    @Bean
    public KafkaTemplate<String, AudioChunkEnvelope> audioChunkKafkaTemplate(
            ProducerFactory<String, AudioChunkEnvelope> producerFactory) {
        KafkaTemplate<String, AudioChunkEnvelope> template = new KafkaTemplate<>(producerFactory);
        template.setObservationEnabled(true);
        observationRegistryProvider.ifAvailable(template::setObservationRegistry);
        return template;
    }

    @Bean
    @Fallback
    @ConditionalOnMissingBean(KafkaHeadersTracePropagator.class)
    public KafkaHeadersTracePropagator noOpGatewayKafkaHeadersTracePropagator() {
        return KafkaHeadersTracePropagator.noOp();
    }

    @Bean
    @Fallback
    @ConditionalOnMissingBean(KafkaAckCallback.class)
    public KafkaAckCallback noOpKafkaAckCallback() {
        return new NoOpKafkaAckCallback();
    }
}
