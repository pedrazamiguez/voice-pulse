package com.voicepulse.routing.infrastructure.kafka.config;

import com.voicepulse.routing.infrastructure.config.RoutingProperties;
import com.voicepulse.routing.infrastructure.metrics.MeteringTicketIntentRecordInterceptor;
import com.voicepulse.shared.infrastructure.kafka.serializer.TicketFormFilledEventDeserializer;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import java.util.HashMap;
import java.util.Map;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.RecordDeserializationException;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.MicrometerConsumerListener;
import org.springframework.kafka.core.MicrometerProducerListener;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Spring Kafka consumer and Dead-Letter Queue (DLQ) recovery configuration for consuming {@code
 * TicketFormFilledEvent} envelopes from {@code telephony.tickets.intent}.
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
public class RoutingKafkaConsumerConfiguration {

    private final @NonNull KafkaProperties kafkaProperties;
    private final @NonNull RoutingKafkaProperties routingKafkaProperties;
    private final @NonNull RoutingKafkaTuningProperties tuningProperties;
    private final @NonNull RoutingProperties routingProperties;
    private final @NonNull ObjectProvider<MeterRegistry> meterRegistryProvider;
    private final @NonNull ObjectProvider<ObservationRegistry> observationRegistryProvider;

    @Bean
    public ConsumerFactory<String, Object> routingTicketIntentConsumerFactory() {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildConsumerProperties());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, routingProperties.consumerGroup());
        props.put(
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, routingKafkaProperties.autoOffsetReset());
        props.put(
                ConsumerConfig.MAX_POLL_RECORDS_CONFIG, tuningProperties.consumerMaxPollRecords());
        props.put(ConsumerConfig.FETCH_MIN_BYTES_CONFIG, tuningProperties.consumerFetchMinBytes());
        props.put(
                ConsumerConfig.FETCH_MAX_WAIT_MS_CONFIG,
                (int) tuningProperties.consumerFetchMaxWait().toMillis());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(
                ErrorHandlingDeserializer.KEY_DESERIALIZER_CLASS,
                StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(
                ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS,
                TicketFormFilledEventDeserializer.class.getName());
        DefaultKafkaConsumerFactory<String, Object> factory =
                new DefaultKafkaConsumerFactory<>(props);
        meterRegistryProvider.ifAvailable(
                registry -> factory.addListener(new MicrometerConsumerListener<>(registry)));
        return factory;
    }

    @Bean
    public ProducerFactory<Object, Object> routingDlqProducerFactory() {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildProducerProperties());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        DefaultKafkaProducerFactory<Object, Object> factory =
                new DefaultKafkaProducerFactory<>(props);
        meterRegistryProvider.ifAvailable(
                registry -> factory.addListener(new MicrometerProducerListener<>(registry)));
        return factory;
    }

    @Bean
    public KafkaTemplate<Object, Object> routingDlqKafkaTemplate(
            ProducerFactory<Object, Object> routingDlqProducerFactory) {
        KafkaTemplate<Object, Object> template = new KafkaTemplate<>(routingDlqProducerFactory);
        template.setObservationEnabled(true);
        observationRegistryProvider.ifAvailable(template::setObservationRegistry);
        return template;
    }

    @Bean
    public DeadLetterPublishingRecoverer routingDlqRecoverer(
            KafkaTemplate<Object, Object> routingDlqKafkaTemplate) {
        return new DeadLetterPublishingRecoverer(
                routingDlqKafkaTemplate,
                (record, exception) -> new TopicPartition(routingKafkaProperties.dlqTopic(), -1));
    }

    @Bean
    public CommonErrorHandler routingKafkaCommonErrorHandler(
            DeadLetterPublishingRecoverer routingDlqRecoverer) {
        DefaultErrorHandler errorHandler =
                new DefaultErrorHandler(
                        routingDlqRecoverer,
                        new FixedBackOff(
                                routingKafkaProperties.retryBackoff().toMillis(),
                                routingKafkaProperties.maxRetries()));
        errorHandler.addNotRetryableExceptions(
                DeserializationException.class,
                MessageConversionException.class,
                RecordDeserializationException.class);
        errorHandler.setCommitRecovered(true);
        return errorHandler;
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, Object>
            routingTicketIntentKafkaListenerContainerFactory(
                    ConsumerFactory<String, Object> routingTicketIntentConsumerFactory,
                    CommonErrorHandler routingKafkaCommonErrorHandler) {
        ConcurrentKafkaListenerContainerFactory<String, Object> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(routingTicketIntentConsumerFactory);
        factory.setCommonErrorHandler(routingKafkaCommonErrorHandler);
        factory.setConcurrency(routingKafkaProperties.concurrency());
        factory.getContainerProperties().setObservationEnabled(true);
        meterRegistryProvider.ifAvailable(
                registry ->
                        factory.setRecordInterceptor(
                                new MeteringTicketIntentRecordInterceptor(registry)));
        return factory;
    }
}
