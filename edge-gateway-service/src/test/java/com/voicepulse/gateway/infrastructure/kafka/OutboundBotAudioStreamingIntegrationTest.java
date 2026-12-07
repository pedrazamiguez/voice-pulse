package com.voicepulse.gateway.infrastructure.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.voicepulse.gateway.domain.model.CallSession;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.gateway.infrastructure.ws.CallBridgeRegistry;
import com.voicepulse.shared.event.BargeInInterrupt;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.event.OperatorRerouteSignal;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import com.voicepulse.shared.infrastructure.kafka.serializer.CallControlEnvelopeSerializer;
import com.voicepulse.shared.infrastructure.kafka.serializer.OutboundAudioChunkEnvelopeSerializer;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.CallSessionId;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.util.ResourceLeakDetector;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import org.springframework.web.reactive.socket.client.WebSocketClient;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
            "spring.kafka.consumer.auto-offset-reset=earliest",
            "voicepulse.gateway.audio-publisher=kafka",
            "voicepulse.gateway.kafka.topic=telephony.calls.raw",
            "voicepulse.gateway.kafka.control-topic=telephony.calls.control",
            "voicepulse.gateway.kafka.outbound-topic=telephony.calls.outbound",
            "voicepulse.gateway.kafka.consumer-group=edge-gateway-outbound-it-control-group",
            "voicepulse.gateway.kafka.outbound-consumer.consumer-group=edge-gateway-outbound-it-group"
        })
@EmbeddedKafka(
        controlledShutdown = true,
        topics = {"telephony.calls.raw", "telephony.calls.control", "telephony.calls.outbound"},
        partitions = 1)
@DirtiesContext
@DisplayName("Outbound Bot TTS Audio Streaming & Preemption Integration Tests")
class OutboundBotAudioStreamingIntegrationTest {

    private static final String OUTBOUND_TOPIC = "telephony.calls.outbound";
    private static final String CONTROL_TOPIC = "telephony.calls.control";
    private static final int FRAME_BYTES = 640;
    private static final int BOT_TAG = 100;
    private static final int OPERATOR_TAG = 200;

    private static ListAppender<ILoggingEvent> logAppender;
    private static Logger leakDetectorLogger;
    private static Logger rootLogger;

    @LocalServerPort private int port;

    @Autowired private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired private KafkaListenerEndpointRegistry kafkaListenerEndpointRegistry;

    @Autowired private ConcurrentSessionRegistry sessionRegistry;

    @Autowired private CallBridgeRegistry callBridgeRegistry;

    private final WebSocketClient webSocketClient = new ReactorNettyWebSocketClient();

    private KafkaTemplate<String, OutboundAudioChunkEnvelope> outboundTemplate;
    private KafkaTemplate<String, CallControlEnvelope> controlTemplate;
    private KafkaTemplate<String, byte[]> rawBytesTemplate;

    @BeforeAll
    static void configureNettyLeakDetection() {
        ResourceLeakDetector.setLevel(ResourceLeakDetector.Level.PARANOID);
        System.setProperty("io.netty.leakDetection.level", "PARANOID");

        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        logAppender = new ListAppender<>();
        logAppender.setContext(context);
        logAppender.start();

        leakDetectorLogger = context.getLogger(ResourceLeakDetector.class);
        leakDetectorLogger.addAppender(logAppender);

        rootLogger = context.getLogger(Logger.ROOT_LOGGER_NAME);
        rootLogger.addAppender(logAppender);
    }

    @AfterAll
    static void tearDownLeakDetector() {
        if (leakDetectorLogger != null && logAppender != null) {
            leakDetectorLogger.detachAppender(logAppender);
        }
        if (rootLogger != null && logAppender != null) {
            rootLogger.detachAppender(logAppender);
        }
    }

    @BeforeEach
    void setUp() {
        if (logAppender != null) {
            synchronized (logAppender) {
                logAppender.list.clear();
            }
        }

        for (MessageListenerContainer container :
                kafkaListenerEndpointRegistry.getListenerContainers()) {
            ContainerTestUtils.waitForAssignment(container, 1);
        }

        Map<String, Object> outboundProps = KafkaTestUtils.producerProps(embeddedKafkaBroker);
        outboundProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        outboundProps.put(
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG,
                OutboundAudioChunkEnvelopeSerializer.class);
        outboundTemplate = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(outboundProps));

        Map<String, Object> controlProps = KafkaTestUtils.producerProps(embeddedKafkaBroker);
        controlProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        controlProps.put(
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, CallControlEnvelopeSerializer.class);
        controlTemplate = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(controlProps));

        Map<String, Object> rawProps = KafkaTestUtils.producerProps(embeddedKafkaBroker);
        rawProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        rawProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
        rawBytesTemplate = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(rawProps));
    }

    @AfterEach
    void tearDown() {
        if (outboundTemplate != null) {
            outboundTemplate.destroy();
        }
        if (controlTemplate != null) {
            controlTemplate.destroy();
        }
        if (rawBytesTemplate != null) {
            rawBytesTemplate.destroy();
        }

        System.gc();
        ByteBuf triggerBuf = Unpooled.buffer(1);
        triggerBuf.release();

        List<ILoggingEvent> events;
        synchronized (logAppender) {
            events = new ArrayList<>(logAppender.list);
        }

        List<String> leakErrors =
                events.stream()
                        .filter(
                                event ->
                                        event.getMessage().contains("LEAK:")
                                                || event.getFormattedMessage().contains("LEAK:")
                                                || (event.getLevel() == Level.ERROR
                                                        && event.getLoggerName()
                                                                .contains("ResourceLeakDetector")))
                        .map(ILoggingEvent::getFormattedMessage)
                        .toList();

        assertThat(leakErrors)
                .as("Zero Netty ByteBuf memory leaks permitted under PARANOID level")
                .isEmpty();
    }

    @Test
    @DisplayName(
            "streams ordered 640-byte bot TTS frames from telephony.calls.outbound to caller"
                    + " WebSocket and ignores empty final sentinel")
    void streamsOrderedBotAudioFramesAndIgnoresEmptySentinel() throws Exception {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        List<byte[]> receivedBinaryFrames = new CopyOnWriteArrayList<>();
        List<String> receivedTextMessages = new CopyOnWriteArrayList<>();
        Sinks.One<Void> callerStop = Sinks.one();

        CompletableFuture<Void> callerDone =
                connectCaller(sessionId, callerStop, receivedBinaryFrames, receivedTextMessages);

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(
                        () -> {
                            assertThat(sessionRegistry.findById(sessionId)).isPresent();
                            assertThat(sessionRegistry.hasWebSocketSession(sessionId)).isTrue();
                        });

        for (int seq = 0; seq < 3; seq++) {
            outboundTemplate.send(
                    OUTBOUND_TOPIC,
                    callId.toString(),
                    new OutboundAudioChunkEnvelope(
                            callId,
                            1L,
                            seq,
                            Instant.now(),
                            encodeTaggedFrame(BOT_TAG, seq),
                            false));
        }
        // Zero-byte end-of-turn sentinel must not be emitted as an empty WebSocket frame
        outboundTemplate.send(
                OUTBOUND_TOPIC,
                callId.toString(),
                new OutboundAudioChunkEnvelope(callId, 1L, 3L, Instant.now(), new byte[0], true));

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(receivedBinaryFrames).hasSize(3));

        for (int i = 0; i < 3; i++) {
            byte[] payload = receivedBinaryFrames.get(i);
            assertThat(payload).hasSize(FRAME_BYTES);
            ByteBuffer buf = ByteBuffer.wrap(payload);
            assertThat(buf.getInt(0)).isEqualTo(BOT_TAG);
            assertThat(buf.getInt(4)).isEqualTo(i);
        }

        callerStop.tryEmitEmpty();
        callerDone.get(5, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName(
            "BargeInInterrupt on telephony.calls.control emits INTERRUPT JSON signal to caller"
                    + " WebSocket")
    void bargeInInterruptEmitsInterruptSignalToCaller() throws Exception {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        List<byte[]> receivedBinaryFrames = new CopyOnWriteArrayList<>();
        List<String> receivedTextMessages = new CopyOnWriteArrayList<>();
        Sinks.One<Void> callerStop = Sinks.one();

        CompletableFuture<Void> callerDone =
                connectCaller(sessionId, callerStop, receivedBinaryFrames, receivedTextMessages);

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(
                        () -> assertThat(sessionRegistry.hasWebSocketSession(sessionId)).isTrue());

        outboundTemplate.send(
                OUTBOUND_TOPIC,
                callId.toString(),
                new OutboundAudioChunkEnvelope(
                        callId, 1L, 0L, Instant.now(), encodeTaggedFrame(BOT_TAG, 0), false));

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(receivedBinaryFrames).hasSize(1));

        controlTemplate.send(
                CONTROL_TOPIC,
                callId.toString(),
                new BargeInInterrupt(callId, 10L, Instant.now(), 120L));

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(
                        () ->
                                assertThat(receivedTextMessages)
                                        .anyMatch(
                                                msg ->
                                                        msg.contains("\"op\":\"INTERRUPT\"")
                                                                && msg.contains(
                                                                        callId.toString())));

        callerStop.tryEmitEmpty();
        callerDone.get(5, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName(
            "OperatorRerouteSignal flushes bot audio, preempts stale bot TTS frames, and relays"
                    + " live operator PCM")
    void operatorBridgePreemptsStaleBotFramesAndRelaysOperatorAudio() throws Exception {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        String operatorId = "op-bridge-174";
        List<byte[]> callerReceivedFrames = new CopyOnWriteArrayList<>();
        List<String> callerControlMessages = new CopyOnWriteArrayList<>();
        Sinks.One<Void> callerStop = Sinks.one();

        CompletableFuture<Void> callerDone =
                connectCaller(sessionId, callerStop, callerReceivedFrames, callerControlMessages);

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(
                        () -> assertThat(sessionRegistry.hasWebSocketSession(sessionId)).isTrue());

        // Pre-bridge bot TTS frames arrive cleanly
        outboundTemplate.send(
                OUTBOUND_TOPIC,
                callId.toString(),
                new OutboundAudioChunkEnvelope(
                        callId, 1L, 0L, Instant.now(), encodeTaggedFrame(BOT_TAG, 0), false));

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(callerReceivedFrames).hasSize(1));

        // Activate human operator bridge via Kafka control signal
        String endpoint = "/ws/operators/" + operatorId + "/calls/" + callId + "/audio";
        controlTemplate.send(
                CONTROL_TOPIC,
                callId.toString(),
                new OperatorRerouteSignal(callId, 20L, Instant.now(), operatorId, endpoint));

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(
                        () -> {
                            assertThat(sessionRegistry.findById(sessionId))
                                    .isPresent()
                                    .get()
                                    .extracting(CallSession::isBridged)
                                    .isEqualTo(true);
                            assertThat(callerControlMessages)
                                    .anyMatch(msg -> msg.contains("\"op\":\"INTERRUPT\""));
                        });

        // Connect operator WebSocket
        Sinks.Many<byte[]> operatorOutbound = Sinks.many().unicast().onBackpressureBuffer();
        Sinks.One<Void> operatorStop = Sinks.one();
        CompletableFuture<Void> operatorDone =
                webSocketClient
                        .execute(
                                operatorUri(operatorId, callId),
                                session ->
                                        Mono.when(
                                                session.send(
                                                                operatorOutbound
                                                                        .asFlux()
                                                                        .takeUntilOther(
                                                                                operatorStop
                                                                                        .asMono())
                                                                        .map(
                                                                                bytes ->
                                                                                        session
                                                                                                .binaryMessage(
                                                                                                        f ->
                                                                                                                f
                                                                                                                        .wrap(
                                                                                                                                bytes))))
                                                        .then(session.close()),
                                                session.receive().then()))
                        .toFuture();

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(
                        () ->
                                assertThat(callBridgeRegistry.getConnectedSession(sessionId))
                                        .isPresent());

        // Publish stale bot TTS frames (must be suppressed) and live operator frames (must arrive)
        outboundTemplate.send(
                OUTBOUND_TOPIC,
                callId.toString(),
                new OutboundAudioChunkEnvelope(
                        callId, 1L, 1L, Instant.now(), encodeTaggedFrame(BOT_TAG, 99), false));
        outboundTemplate.send(
                OUTBOUND_TOPIC,
                callId.toString(),
                new OutboundAudioChunkEnvelope(
                        callId, 1L, 2L, Instant.now(), encodeTaggedFrame(BOT_TAG, 100), false));

        operatorOutbound.tryEmitNext(encodeTaggedFrame(OPERATOR_TAG, 0));
        operatorOutbound.tryEmitNext(encodeTaggedFrame(OPERATOR_TAG, 1));

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(
                        () -> {
                            long operatorFrameCount =
                                    callerReceivedFrames.stream()
                                            .filter(
                                                    f ->
                                                            ByteBuffer.wrap(f).getInt(0)
                                                                    == OPERATOR_TAG)
                                            .count();
                            assertThat(operatorFrameCount).isEqualTo(2);
                        });

        // Confirm only the single pre-bridge bot frame was ever delivered
        long botFrameCount =
                callerReceivedFrames.stream()
                        .filter(f -> ByteBuffer.wrap(f).getInt(0) == BOT_TAG)
                        .count();
        assertThat(botFrameCount).isEqualTo(1);

        operatorStop.tryEmitEmpty();
        operatorDone.get(5, TimeUnit.SECONDS);
        callerStop.tryEmitEmpty();
        callerDone.get(5, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName(
            "resilient to abrupt caller disconnect and poison-pill frames without stalling"
                    + " subsequent calls or leaking ByteBufs")
    void resilientToDisconnectAndPoisonPillWithoutLeaks() throws Exception {
        CallId callId1 = CallId.generate();
        CallSessionId sessionId1 = CallSessionId.fromCallId(callId1);
        List<byte[]> received1 = new CopyOnWriteArrayList<>();
        Sinks.One<Void> stop1 = Sinks.one();

        CompletableFuture<Void> done1 =
                connectCaller(sessionId1, stop1, received1, new CopyOnWriteArrayList<>());

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(
                        () -> assertThat(sessionRegistry.hasWebSocketSession(sessionId1)).isTrue());

        // Abruptly disconnect caller 1
        stop1.tryEmitEmpty();
        done1.get(5, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(
                        () ->
                                assertThat(sessionRegistry.hasWebSocketSession(sessionId1))
                                        .isFalse());

        // Send stale frames for disconnected caller 1 + malformed poison-pill payload
        outboundTemplate.send(
                OUTBOUND_TOPIC,
                callId1.toString(),
                new OutboundAudioChunkEnvelope(
                        callId1, 1L, 0L, Instant.now(), encodeTaggedFrame(BOT_TAG, 0), false));
        rawBytesTemplate.send(
                OUTBOUND_TOPIC,
                callId1.toString(),
                "CORRUPT_POISON_PILL".getBytes(StandardCharsets.UTF_8));

        // Connect healthy caller 2 and verify outbound consumer continues processing cleanly
        CallId callId2 = CallId.generate();
        CallSessionId sessionId2 = CallSessionId.fromCallId(callId2);
        List<byte[]> received2 = new CopyOnWriteArrayList<>();
        Sinks.One<Void> stop2 = Sinks.one();

        CompletableFuture<Void> done2 =
                connectCaller(sessionId2, stop2, received2, new CopyOnWriteArrayList<>());

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(
                        () -> assertThat(sessionRegistry.hasWebSocketSession(sessionId2)).isTrue());

        outboundTemplate.send(
                OUTBOUND_TOPIC,
                callId2.toString(),
                new OutboundAudioChunkEnvelope(
                        callId2, 2L, 0L, Instant.now(), encodeTaggedFrame(BOT_TAG, 7), false));

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(received2).hasSize(1));

        ByteBuffer buf = ByteBuffer.wrap(received2.getFirst());
        assertThat(buf.getInt(0)).isEqualTo(BOT_TAG);
        assertThat(buf.getInt(4)).isEqualTo(7);

        stop2.tryEmitEmpty();
        done2.get(5, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("caller WebSocket PING control frame receives PONG round-trip without leaks")
    void callerPingReceivesPongWithoutLeaks() throws Exception {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        List<String> receivedTextMessages = new CopyOnWriteArrayList<>();
        Sinks.Many<String> outboundText = Sinks.many().unicast().onBackpressureBuffer();
        Sinks.One<Void> callerStop = Sinks.one();

        CompletableFuture<Void> callerDone =
                webSocketClient
                        .execute(
                                callerUri(sessionId),
                                session -> {
                                    Mono<Void> send =
                                            session.send(
                                                            outboundText
                                                                    .asFlux()
                                                                    .takeUntilOther(
                                                                            callerStop.asMono())
                                                                    .map(session::textMessage))
                                                    .then(session.close());
                                    Mono<Void> receive =
                                            session.receive()
                                                    .doOnNext(
                                                            msg -> {
                                                                if (msg.getType()
                                                                        == WebSocketMessage.Type
                                                                                .TEXT) {
                                                                    receivedTextMessages.add(
                                                                            msg.getPayloadAsText());
                                                                }
                                                            })
                                                    .then();
                                    return Mono.when(send, receive);
                                })
                        .toFuture();

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(
                        () -> assertThat(sessionRegistry.hasWebSocketSession(sessionId)).isTrue());

        outboundText.tryEmitNext("{\"type\":\"PING\",\"ts\":4242.25}");

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(
                        () ->
                                assertThat(receivedTextMessages)
                                        .anyMatch(
                                                msg ->
                                                        msg.contains("\"type\":\"PONG\"")
                                                                && msg.contains(callId.toString())
                                                                && msg.contains("4242.25")));

        callerStop.tryEmitEmpty();
        callerDone.get(5, TimeUnit.SECONDS);
    }

    private CompletableFuture<Void> connectCaller(
            CallSessionId sessionId,
            Sinks.One<Void> stopSignal,
            List<byte[]> binaryFrames,
            List<String> textMessages) {
        return webSocketClient
                .execute(
                        callerUri(sessionId),
                        session -> {
                            Mono<Void> keepOpen =
                                    session.send(stopSignal.asMono().thenMany(Mono.empty()))
                                            .then(session.close());
                            Mono<Void> receive =
                                    session.receive()
                                            .doOnNext(
                                                    msg -> {
                                                        if (msg.getType()
                                                                == WebSocketMessage.Type.TEXT) {
                                                            textMessages.add(
                                                                    msg.getPayloadAsText());
                                                        } else if (msg.getType()
                                                                == WebSocketMessage.Type.BINARY) {
                                                            DataBuffer buf = msg.getPayload();
                                                            byte[] bytes =
                                                                    new byte
                                                                            [buf
                                                                                    .readableByteCount()];
                                                            buf.read(bytes);
                                                            binaryFrames.add(bytes);
                                                        }
                                                    })
                                            .then();
                            return Mono.when(keepOpen, receive);
                        })
                .toFuture();
    }

    private URI callerUri(CallSessionId sessionId) {
        return URI.create("ws://localhost:" + port + "/ws/calls/" + sessionId + "/audio");
    }

    private URI operatorUri(String operatorId, CallId callId) {
        return URI.create(
                "ws://localhost:"
                        + port
                        + "/ws/operators/"
                        + operatorId
                        + "/calls/"
                        + callId
                        + "/audio");
    }

    private static byte[] encodeTaggedFrame(int tag, int seq) {
        byte[] bytes = new byte[FRAME_BYTES];
        ByteBuffer buf = ByteBuffer.wrap(bytes);
        buf.putInt(0, tag);
        buf.putInt(4, seq);
        return bytes;
    }
}
