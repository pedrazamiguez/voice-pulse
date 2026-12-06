package com.voicepulse.gateway.infrastructure.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.shared.infrastructure.tracing.W3cTraceConstants;
import io.micrometer.tracing.propagation.Propagator;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import reactor.core.publisher.Mono;

@AutoConfigureObservability
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
            "voicepulse.gateway.audio-publisher=kafka",
            "voicepulse.gateway.kafka.topic=telephony.calls.raw",
            "voicepulse.gateway.kafka.control-topic=telephony.calls.control",
            "voicepulse.gateway.kafka.consumer-group=edge-gateway-tracing-it-group",
            "management.tracing.sampling.probability=1.0",
            "management.otlp.tracing.export.enabled=false"
        })
@EmbeddedKafka(
        controlledShutdown = true,
        topics = {"telephony.calls.raw", "telephony.calls.control", "telephony.calls.outbound"},
        partitions = 1)
@DirtiesContext
@DisplayName("Edge Gateway End-to-End Distributed Tracing Integration Tests")
class EdgeGatewayTracingIntegrationTest {

    @LocalServerPort private int port;

    @Autowired private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired private WebSocketTraceBridge traceBridge;

    @Autowired private Propagator propagator;

    @Test
    @DisplayName("Propagates W3C traceparent from WebSocket handshake into Kafka raw audio headers")
    void shouldPropagateTraceParentFromWebSocketToKafka() {
        assertThat(traceBridge).isInstanceOf(MicrometerWebSocketTraceBridge.class);
        assertThat(propagator.fields()).contains(W3cTraceConstants.TRACEPARENT_HEADER);
        String traceId = "4bf92f3577b34da6a3ce929d0e0e4736";
        String incomingTraceparent = "00-" + traceId + "-00f067aa0ba902b7-01";
        UUID callId = UUID.randomUUID();

        Map<String, Object> consumerProps =
                KafkaTestUtils.consumerProps(
                        "edge-gateway-tracing-verifier", "true", embeddedKafkaBroker);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        DefaultKafkaConsumerFactory<String, byte[]> consumerFactory =
                new DefaultKafkaConsumerFactory<>(
                        consumerProps, new StringDeserializer(), new ByteArrayDeserializer());

        try (Consumer<String, byte[]> consumer = consumerFactory.createConsumer()) {
            embeddedKafkaBroker.consumeFromAnEmbeddedTopic(consumer, "telephony.calls.raw");

            HttpHeaders headers = new HttpHeaders();
            headers.add(W3cTraceConstants.TRACEPARENT_HEADER, incomingTraceparent);

            ReactorNettyWebSocketClient client = new ReactorNettyWebSocketClient();
            URI uri = URI.create("ws://localhost:" + port + "/ws/calls/" + callId + "/audio");
            byte[] pcmPayload = new byte[] {1, 2, 3, 4, 5, 6, 7, 8};

            client.execute(
                            uri,
                            headers,
                            session ->
                                    session.send(
                                                    Mono.just(
                                                            session.binaryMessage(
                                                                    factory ->
                                                                            factory.wrap(
                                                                                    pcmPayload))))
                                            .then(session.close()))
                    .block(Duration.ofSeconds(10));

            ConsumerRecord<String, byte[]> record =
                    KafkaTestUtils.getSingleRecord(
                            consumer, "telephony.calls.raw", Duration.ofSeconds(10));
            assertThat(record.key()).isEqualTo(callId.toString());
            Header traceparentHeader =
                    record.headers().lastHeader(W3cTraceConstants.TRACEPARENT_HEADER);
            assertThat(traceparentHeader).isNotNull();
            String propagated = new String(traceparentHeader.value(), StandardCharsets.UTF_8);
            assertThat(propagated).contains(traceId);
        }
    }
}
