package com.voicepulse.gateway.infrastructure.config;

import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import com.voicepulse.shared.infrastructure.kafka.serializer.OutboundAudioChunkEnvelopeDeserializer;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.HashMap;
import java.util.Map;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.errors.RecordDeserializationException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.MicrometerConsumerListener;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Spring Kafka consumer configuration for receiving synthesized {@link OutboundAudioChunkEnvelope}
 * frames from {@code telephony.calls.outbound} with poison-pill isolation.
 */
@Configuration
@EnableConfigurationProperties({
    GatewayKafkaProperties.class,
    GatewayKafkaOutboundConsumerProperties.class,
    KafkaProperties.class
})
@RequiredArgsConstructor
public class GatewayKafkaOutboundConsumerConfiguration {

    private final @NonNull KafkaProperties kafkaProperties;
    private final @NonNull GatewayKafkaOutboundConsumerProperties outboundConsumerProperties;
    private final @NonNull ObjectProvider<MeterRegistry> meterRegistryProvider;

    @Bean
    public ConsumerFactory<String, OutboundAudioChunkEnvelope> outboundAudioConsumerFactory() {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildConsumerProperties());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, outboundConsumerProperties.consumerGroup());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(
                ErrorHandlingDeserializer.KEY_DESERIALIZER_CLASS,
                StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(
                ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS,
                OutboundAudioChunkEnvelopeDeserializer.class.getName());

        DefaultKafkaConsumerFactory<String, OutboundAudioChunkEnvelope> factory =
                new DefaultKafkaConsumerFactory<>(props);
        meterRegistryProvider.ifAvailable(
                registry -> factory.addListener(new MicrometerConsumerListener<>(registry)));
        return factory;
    }

    @Bean
    public CommonErrorHandler outboundAudioKafkaErrorHandler() {
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(new FixedBackOff(0L, 0L));
        errorHandler.addNotRetryableExceptions(
                DeserializationException.class,
                MessageConversionException.class,
                RecordDeserializationException.class);
        errorHandler.setCommitRecovered(true);
        return errorHandler;
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, OutboundAudioChunkEnvelope>
            outboundAudioKafkaListenerContainerFactory(
                    ConsumerFactory<String, OutboundAudioChunkEnvelope>
                            outboundAudioConsumerFactory,
                    @Qualifier("outboundAudioKafkaErrorHandler")
                            CommonErrorHandler outboundAudioKafkaErrorHandler) {
        ConcurrentKafkaListenerContainerFactory<String, OutboundAudioChunkEnvelope> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(outboundAudioConsumerFactory);
        factory.setCommonErrorHandler(outboundAudioKafkaErrorHandler);
        factory.setConcurrency(outboundConsumerProperties.concurrency());
        factory.getContainerProperties().setObservationEnabled(true);
        return factory;
    }
}
