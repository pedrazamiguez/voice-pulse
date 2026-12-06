package com.voicepulse.conversation.infrastructure.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.voicepulse.conversation.application.registry.ConversationSessionRegistry;
import com.voicepulse.conversation.domain.ports.inbound.ProgressConversationUseCase;
import com.voicepulse.conversation.domain.statemachine.CallSessionState;
import com.voicepulse.conversation.domain.statemachine.ConversationSession;
import com.voicepulse.conversation.infrastructure.kafka.sequence.MonotonicSequenceVerifier;
import com.voicepulse.conversation.infrastructure.kafka.sequence.SequenceVerificationMetrics;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.event.CallStarted;
import com.voicepulse.shared.event.CallTerminated;
import com.voicepulse.shared.infrastructure.kafka.serializer.CallControlEnvelopeSerializer;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(
        properties = {
            "voicepulse.conversation.kafka.enabled=true",
            "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
            "voicepulse.conversation.kafka.concurrency=2",
            "voicepulse.conversation.kafka.control-consumer.concurrency=2",
            "voicepulse.kafka.topics.raw.partitions=2",
            "voicepulse.kafka.topics.control.partitions=2",
            "voicepulse.kafka.topics.outbound.partitions=2",
            "voicepulse.kafka.topics.tickets-intent.partitions=2",
            "voicepulse.kafka.topics.dlq.partitions=1"
        })
@EmbeddedKafka(
        controlledShutdown = true,
        topics = {
            "telephony.calls.raw",
            "telephony.calls.control",
            "telephony.calls.outbound",
            "telephony.tickets.intent",
            "telephony.calls.dlq"
        },
        partitions = 2)
@DirtiesContext
@DisplayName("KafkaCallControlConsumer Kafka Integration Tests")
class KafkaCallControlConsumerIntegrationTest {

    private static final String CONTROL_TOPIC = "telephony.calls.control";

    @Autowired private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired private KafkaListenerEndpointRegistry kafkaListenerEndpointRegistry;

    @Autowired private ProgressConversationUseCase progressConversationUseCase;

    @Autowired private ConversationSessionRegistry sessionRegistry;

    @Autowired private MonotonicSequenceVerifier sequenceVerifier;

    private KafkaTemplate<String, CallControlEnvelope> controlProducer;

    @BeforeEach
    void setUp() {
        for (MessageListenerContainer container :
                kafkaListenerEndpointRegistry.getListenerContainers()) {
            ContainerTestUtils.waitForAssignment(container, 2);
        }

        Map<String, Object> producerProps = KafkaTestUtils.producerProps(embeddedKafkaBroker);
        producerProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        producerProps.put(
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, CallControlEnvelopeSerializer.class);
        controlProducer = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(producerProps));
    }

    @AfterEach
    void tearDown() {
        if (controlProducer != null) {
            controlProducer.destroy();
        }
        sessionRegistry.clear();
        sequenceVerifier.clear();
    }

    @Test
    @DisplayName(
            "Consumes CallStarted to greet session and CallTerminated to evict session and"
                    + " sequence state")
    void consumesCallStartedAndCallTerminatedLifecycleEvents() {
        CallId callId = CallId.generate();
        Instant startedAt = Instant.now();

        sequenceVerifier.verify(callId, 0L);
        assertThat(sequenceVerifier.getMetrics(callId).totalFramesProcessed()).isEqualTo(1L);

        controlProducer.send(
                CONTROL_TOPIC,
                callId.toString(),
                new CallStarted(callId, 0L, startedAt, AudioFormat.PCM_16KHZ_MONO));

        await().atMost(Duration.ofSeconds(10))
                .untilAsserted(
                        () -> {
                            Optional<ConversationSession> sessionOpt =
                                    progressConversationUseCase.findSession(callId);
                            assertThat(sessionOpt).isPresent();
                            assertThat(sessionOpt.get().state())
                                    .isInstanceOf(CallSessionState.Greeting.class);
                        });

        controlProducer.send(
                CONTROL_TOPIC,
                callId.toString(),
                new CallTerminated(callId, 1L, startedAt.plusSeconds(5), "CLIENT_HANGUP"));

        await().atMost(Duration.ofSeconds(10))
                .untilAsserted(
                        () -> {
                            assertThat(progressConversationUseCase.findSession(callId)).isEmpty();
                            assertThat(sequenceVerifier.getMetrics(callId))
                                    .isEqualTo(SequenceVerificationMetrics.empty());
                        });
    }
}
