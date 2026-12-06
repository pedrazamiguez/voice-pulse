package com.voicepulse.conversation.infrastructure.kafka.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.infrastructure.kafka.serializer.CallControlEnvelopeDeserializer;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.HashMap;
import java.util.Map;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.MicrometerConsumerListener;
import org.springframework.kafka.listener.CommonErrorHandler;

/**
 * Spring Kafka consumer infrastructure configuration for receiving {@link CallControlEnvelope}
 * lifecycle signaling events on {@code telephony.calls.control}.
 */
@Configuration
@EnableConfigurationProperties({
    ConversationKafkaControlConsumerProperties.class,
    KafkaTopicProperties.class,
    KafkaProperties.class
})
@ConditionalOnProperty(
        prefix = "voicepulse.conversation.kafka",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
@RequiredArgsConstructor
public class ConversationKafkaControlConsumerConfiguration {

    private final @NonNull KafkaProperties kafkaProperties;
    private final @NonNull ConversationKafkaControlConsumerProperties controlConsumerProperties;
    private final @NonNull ObjectMapper objectMapper;
    private final @NonNull ObjectProvider<MeterRegistry> meterRegistryProvider;

    @Bean
    public ConsumerFactory<String, CallControlEnvelope> callControlConsumerFactory() {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildConsumerProperties());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, controlConsumerProperties.consumerGroup());
        props.put(
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,
                controlConsumerProperties.autoOffsetReset());
        DefaultKafkaConsumerFactory<String, CallControlEnvelope> factory =
                new DefaultKafkaConsumerFactory<>(
                        props,
                        new StringDeserializer(),
                        new CallControlEnvelopeDeserializer(objectMapper));
        meterRegistryProvider.ifAvailable(
                registry -> factory.addListener(new MicrometerConsumerListener<>(registry)));
        return factory;
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, CallControlEnvelope>
            callControlKafkaListenerContainerFactory(
                    ConsumerFactory<String, CallControlEnvelope> callControlConsumerFactory,
                    ObjectProvider<CommonErrorHandler> commonErrorHandlerProvider) {
        ConcurrentKafkaListenerContainerFactory<String, CallControlEnvelope> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(callControlConsumerFactory);
        factory.setConcurrency(controlConsumerProperties.concurrency());
        commonErrorHandlerProvider.ifAvailable(factory::setCommonErrorHandler);
        factory.getContainerProperties().setObservationEnabled(true);
        return factory;
    }
}
