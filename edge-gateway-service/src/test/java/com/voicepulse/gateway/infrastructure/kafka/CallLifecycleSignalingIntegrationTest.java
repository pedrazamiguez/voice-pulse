package com.voicepulse.gateway.infrastructure.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.voicepulse.gateway.domain.ports.outbound.CallControlPublisherPort;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.event.CallStarted;
import com.voicepulse.shared.event.CallTerminated;
import com.voicepulse.shared.infrastructure.kafka.serializer.CallControlEnvelopeDeserializer;
import com.voicepulse.shared.model.AudioFormat;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import reactor.core.publisher.Mono;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
            "spring.kafka.consumer.auto-offset-reset=earliest",
            "voicepulse.gateway.audio-publisher=kafka",
            "voicepulse.gateway.kafka.topic=telephony.calls.raw",
            "voicepulse.gateway.kafka.control-topic=telephony.calls.control",
            "voicepulse.gateway.kafka.consumer-group=edge-gateway-lifecycle-it-group"
        })
@EmbeddedKafka(
        controlledShutdown = true,
        topics = {"telephony.calls.raw", "telephony.calls.control", "telephony.calls.outbound"},
        partitions = 1)
@DirtiesContext
@DisplayName("Call Lifecycle Signaling End-to-End Gateway Integration Tests")
class CallLifecycleSignalingIntegrationTest {

    private static final String CONTROL_TOPIC = "telephony.calls.control";

    @LocalServerPort private int port;

    @Autowired private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired private CallControlPublisherPort callControlPublisherPort;

    @Test
    @DisplayName(
            "WebSocket connect and disconnect emit CallStarted and CallTerminated keyed by"
                    + " callId.toString()")
    void webSocketConnectAndDisconnect_emitCallStartedAndCallTerminated() {
        assertThat(callControlPublisherPort).isInstanceOf(KafkaCallControlPublisher.class);

        UUID callUuid = UUID.randomUUID();
        String callIdStr = callUuid.toString();

        Map<String, Object> consumerProps =
                KafkaTestUtils.consumerProps(
                        "lifecycle-verifier-" + callIdStr, "true", embeddedKafkaBroker);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        DefaultKafkaConsumerFactory<String, CallControlEnvelope> consumerFactory =
                new DefaultKafkaConsumerFactory<>(
                        consumerProps,
                        new StringDeserializer(),
                        new CallControlEnvelopeDeserializer());

        try (Consumer<String, CallControlEnvelope> consumer = consumerFactory.createConsumer()) {
            embeddedKafkaBroker.consumeFromAnEmbeddedTopic(consumer, CONTROL_TOPIC);

            ReactorNettyWebSocketClient client = new ReactorNettyWebSocketClient();
            URI uri = URI.create("ws://localhost:" + port + "/ws/calls/" + callIdStr + "/audio");
            byte[] pcmPayload = new byte[640];

            client.execute(
                            uri,
                            session ->
                                    session.send(
                                                    Mono.just(
                                                            session.binaryMessage(
                                                                    factory ->
                                                                            factory.wrap(
                                                                                    pcmPayload))))
                                            .then(session.close()))
                    .block(Duration.ofSeconds(10));

            List<CallControlEnvelope> matched = new ArrayList<>();
            await().atMost(Duration.ofSeconds(10))
                    .untilAsserted(
                            () -> {
                                ConsumerRecords<String, CallControlEnvelope> records =
                                        KafkaTestUtils.getRecords(consumer, Duration.ofMillis(250));
                                for (ConsumerRecord<String, CallControlEnvelope> record : records) {
                                    if (callIdStr.equals(record.key())) {
                                        matched.add(record.value());
                                    }
                                }
                                assertThat(matched).hasSizeGreaterThanOrEqualTo(2);
                            });

            assertThat(matched.get(0)).isInstanceOf(CallStarted.class);
            CallStarted started = (CallStarted) matched.get(0);
            assertThat(started.callId().toString()).isEqualTo(callIdStr);
            assertThat(started.format()).isEqualTo(AudioFormat.PCM_16KHZ_MONO);

            assertThat(matched.get(1)).isInstanceOf(CallTerminated.class);
            CallTerminated terminated = (CallTerminated) matched.get(1);
            assertThat(terminated.callId().toString()).isEqualTo(callIdStr);
            assertThat(terminated.reason()).isEqualTo("CLIENT_HANGUP");
        }
    }
}
