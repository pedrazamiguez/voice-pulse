package com.voicepulse.conversation.infrastructure.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.voicepulse.conversation.ConversationEngineApplication;
import com.voicepulse.conversation.application.registry.ConversationSessionRegistry;
import com.voicepulse.conversation.domain.statemachine.ConversationSession;
import com.voicepulse.conversation.domain.vad.SyntheticAudioTestFactory;
import com.voicepulse.shared.event.AudioChunkEnvelope;
import com.voicepulse.shared.infrastructure.kafka.serializer.AudioChunkEnvelopeSerializer;
import com.voicepulse.shared.infrastructure.tracing.W3cTraceConstants;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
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
        classes = ConversationEngineApplication.class,
        properties = {
            "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
            "voicepulse.conversation.kafka.enabled=true",
            "voicepulse.conversation.kafka.concurrency=1",
            "voicepulse.conversation.kafka.control-consumer.concurrency=1",
            "voicepulse.conversation.kafka.consumer-group=conversation-tracing-it-group",
            "voicepulse.conversation.ai.mode=mock",
            "voicepulse.conversation.barge-in.greeting-grace-period=0ms",
            "voicepulse.conversation.barge-in.min-consecutive-speech-frames=1",
            "management.tracing.sampling.probability=1.0",
            "management.otlp.tracing.export.enabled=false"
        })
@EmbeddedKafka(
        controlledShutdown = true,
        topics = {"telephony.calls.raw", "telephony.calls.control", "telephony.tickets.intent"},
        partitions = 1)
@DirtiesContext
@DisplayName("Conversation Engine End-to-End Distributed Tracing Integration Tests")
class ConversationEngineTracingIntegrationTest {

    @Autowired private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired private KafkaListenerEndpointRegistry kafkaListenerEndpointRegistry;

    @Autowired private ConversationSessionRegistry sessionRegistry;

    @Test
    @DisplayName(
            "Propagates W3C traceparent from telephony.calls.raw through PinnedAudioWorkerPool to"
                    + " telephony.calls.control")
    void shouldPropagateTraceParentFromRawAudioToCallControl() {
        for (MessageListenerContainer container :
                kafkaListenerEndpointRegistry.getListenerContainers()) {
            ContainerTestUtils.waitForAssignment(container, 12);
        }

        String traceId = "4bf92f3577b34da6a3ce929d0e0e4736";
        String incomingTraceparent = "00-" + traceId + "-00f067aa0ba902b7-01";
        CallId callId = CallId.generate();

        Map<String, Object> consumerProps =
                KafkaTestUtils.consumerProps(
                        "conversation-tracing-verifier", "true", embeddedKafkaBroker);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        DefaultKafkaConsumerFactory<String, byte[]> consumerFactory =
                new DefaultKafkaConsumerFactory<>(
                        consumerProps, new StringDeserializer(), new ByteArrayDeserializer());

        Map<String, Object> producerProps = KafkaTestUtils.producerProps(embeddedKafkaBroker);
        DefaultKafkaProducerFactory<String, AudioChunkEnvelope> producerFactory =
                new DefaultKafkaProducerFactory<>(
                        producerProps, new StringSerializer(), new AudioChunkEnvelopeSerializer());
        KafkaTemplate<String, AudioChunkEnvelope> producerTemplate =
                new KafkaTemplate<>(producerFactory);

        try (Consumer<String, byte[]> consumer = consumerFactory.createConsumer()) {
            embeddedKafkaBroker.consumeFromAnEmbeddedTopic(consumer, "telephony.calls.control");

            ConversationSession session = sessionRegistry.getOrCreate(callId, Instant.now());
            session.greet(Instant.now());
            session.startBotTurn(Instant.now());

            byte[] speechPcm = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 16000);
            sendWithTraceParent(producerTemplate, callId, 0L, speechPcm, incomingTraceparent);

            List<ConsumerRecord<String, byte[]>> matched = new ArrayList<>();
            await().atMost(Duration.ofSeconds(15))
                    .untilAsserted(
                            () -> {
                                ConsumerRecords<String, byte[]> records =
                                        consumer.poll(Duration.ofMillis(200));
                                for (ConsumerRecord<String, byte[]> rec : records) {
                                    if (callId.toString().equals(rec.key())) {
                                        matched.add(rec);
                                    }
                                }
                                assertThat(matched)
                                        .anyMatch(
                                                rec ->
                                                        new String(
                                                                        rec.value(),
                                                                        StandardCharsets.UTF_8)
                                                                .contains("BARGE_IN_INTERRUPT"));
                            });

            for (ConsumerRecord<String, byte[]> record : matched) {
                assertThat(record.key()).isEqualTo(callId.toString());
                Header traceparentHeader =
                        record.headers().lastHeader(W3cTraceConstants.TRACEPARENT_HEADER);
                assertThat(traceparentHeader).isNotNull();
                String propagated = new String(traceparentHeader.value(), StandardCharsets.UTF_8);
                assertThat(propagated).contains(traceId);
            }
        } finally {
            producerFactory.destroy();
        }
    }

    private static void sendWithTraceParent(
            KafkaTemplate<String, AudioChunkEnvelope> template,
            CallId callId,
            long seq,
            byte[] pcm,
            String traceparent) {
        AudioChunkEnvelope envelope =
                new AudioChunkEnvelope(callId, seq, Instant.now(), AudioFormat.PCM_16KHZ_MONO, pcm);
        ProducerRecord<String, AudioChunkEnvelope> record =
                new ProducerRecord<>("telephony.calls.raw", callId.toString(), envelope);
        record.headers()
                .add(
                        W3cTraceConstants.TRACEPARENT_HEADER,
                        traceparent.getBytes(StandardCharsets.UTF_8));
        template.send(record);
    }
}
