package com.voicepulse.routing.infrastructure.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.voicepulse.routing.RoutingHandoffApplication;
import com.voicepulse.routing.domain.model.OperatorAvailabilityStatus;
import com.voicepulse.routing.domain.model.OperatorId;
import com.voicepulse.routing.domain.model.OperatorPresence;
import com.voicepulse.routing.domain.model.SkillGroup;
import com.voicepulse.routing.domain.ports.outbound.OperatorPresencePort;
import com.voicepulse.routing.domain.ports.outbound.PriorityCallQueuePort;
import com.voicepulse.routing.domain.ports.outbound.TicketPersistencePort;
import com.voicepulse.shared.event.TicketFormFilledEvent;
import com.voicepulse.shared.infrastructure.kafka.serializer.TicketFormFilledEventSerializer;
import com.voicepulse.shared.infrastructure.tracing.W3cTraceConstants;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.DisruptionReason;
import com.voicepulse.shared.model.FlightNumber;
import com.voicepulse.shared.model.Pnr;
import com.voicepulse.shared.model.RebookingPreference;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;

@AutoConfigureObservability
@SpringBootTest(
        classes = RoutingHandoffApplication.class,
        properties = {
            "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
            "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,org.springframework.boot.autoconfigure.data.redis.RedisReactiveAutoConfiguration,org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration,org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration,org.springframework.boot.autoconfigure.data.jdbc.JdbcRepositoriesAutoConfiguration",
            "voicepulse.routing.kafka.enabled=true",
            "voicepulse.routing.persistence.enabled=false",
            "voicepulse.routing.redis.enabled=false",
            "voicepulse.routing.consumer-group=routing-tracing-it-group",
            "management.tracing.sampling.probability=1.0",
            "management.otlp.tracing.export.enabled=false"
        })
@EmbeddedKafka(
        controlledShutdown = true,
        topics = {"telephony.tickets.intent", "telephony.calls.control", "telephony.calls.dlq"},
        partitions = 1)
@DirtiesContext
@DisplayName("Routing Handoff End-to-End Distributed Tracing Integration Tests")
class RoutingHandoffTracingIntegrationTest {

    @Autowired private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired private KafkaListenerEndpointRegistry kafkaListenerEndpointRegistry;

    @MockBean private TicketPersistencePort ticketPersistencePort;

    @MockBean private PriorityCallQueuePort priorityCallQueuePort;

    @MockBean private OperatorPresencePort operatorPresencePort;

    @Test
    @DisplayName(
            "Propagates W3C traceparent from telephony.tickets.intent to telephony.calls.control")
    void shouldPropagateTraceParentFromTicketIntentToCallControl() {
        for (MessageListenerContainer container :
                kafkaListenerEndpointRegistry.getListenerContainers()) {
            ContainerTestUtils.waitForAssignment(container, 6);
        }

        OperatorId operatorId = new OperatorId("op-gold-1");
        OperatorPresence availableOperator =
                new OperatorPresence(
                        operatorId,
                        "Operator Gold 1",
                        OperatorAvailabilityStatus.AVAILABLE,
                        Set.of(SkillGroup.DISRUPTION_DESK_GOLD),
                        Optional.empty(),
                        Instant.now());
        when(operatorPresencePort.findAvailableBySkillGroup(any(SkillGroup.class)))
                .thenReturn(List.of(availableOperator));
        when(operatorPresencePort.tryClaimOperator(
                        any(OperatorId.class), any(CallId.class), any(Instant.class)))
                .thenReturn(true);

        String traceId = "4bf92f3577b34da6a3ce929d0e0e4736";
        String incomingTraceparent = "00-" + traceId + "-00f067aa0ba902b7-01";
        CallId callId = CallId.generate();

        Map<String, Object> consumerProps =
                KafkaTestUtils.consumerProps(
                        "routing-tracing-verifier", "true", embeddedKafkaBroker);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        DefaultKafkaConsumerFactory<String, byte[]> consumerFactory =
                new DefaultKafkaConsumerFactory<>(
                        consumerProps, new StringDeserializer(), new ByteArrayDeserializer());

        Map<String, Object> producerProps = KafkaTestUtils.producerProps(embeddedKafkaBroker);
        DefaultKafkaProducerFactory<String, TicketFormFilledEvent> producerFactory =
                new DefaultKafkaProducerFactory<>(
                        producerProps,
                        new StringSerializer(),
                        new TicketFormFilledEventSerializer());
        KafkaTemplate<String, TicketFormFilledEvent> producerTemplate =
                new KafkaTemplate<>(producerFactory);

        try (Consumer<String, byte[]> consumer = consumerFactory.createConsumer()) {
            embeddedKafkaBroker.consumeFromAnEmbeddedTopic(consumer, "telephony.calls.control");

            TicketFormFilledEvent event =
                    new TicketFormFilledEvent(
                            callId,
                            UUID.randomUUID(),
                            "Andres Pedraza",
                            new Pnr("A8F9X2"),
                            new FlightNumber("SW-104"),
                            DisruptionReason.CANCELED_WEATHER,
                            RebookingPreference.NEXT_AVAILABLE,
                            true,
                            false,
                            "GOLD",
                            Map.of(),
                            Instant.now());

            ProducerRecord<String, TicketFormFilledEvent> record =
                    new ProducerRecord<>("telephony.tickets.intent", callId.toString(), event);
            record.headers()
                    .add(
                            W3cTraceConstants.TRACEPARENT_HEADER,
                            incomingTraceparent.getBytes(StandardCharsets.UTF_8));
            producerTemplate.send(record);

            ConsumerRecord<String, byte[]> controlRecord =
                    KafkaTestUtils.getSingleRecord(
                            consumer, "telephony.calls.control", Duration.ofSeconds(15));
            assertThat(controlRecord.key()).isEqualTo(callId.toString());
            Header traceparentHeader =
                    controlRecord.headers().lastHeader(W3cTraceConstants.TRACEPARENT_HEADER);
            assertThat(traceparentHeader).isNotNull();
            String propagated = new String(traceparentHeader.value(), StandardCharsets.UTF_8);
            assertThat(propagated).contains(traceId);
        } finally {
            producerFactory.destroy();
        }
    }
}
