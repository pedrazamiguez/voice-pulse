package com.voicepulse.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.voicepulse.conversation.application.registry.ConversationSessionRegistry;
import com.voicepulse.gateway.domain.ports.outbound.SessionRegistryPort;
import com.voicepulse.gateway.infrastructure.ws.CallBridgeRegistry;
import com.voicepulse.routing.infrastructure.ws.dto.OperatorPresenceDto;
import com.voicepulse.routing.infrastructure.ws.dto.OperatorPresenceRequestDto;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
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
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import org.springframework.web.reactive.socket.client.WebSocketClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * Multi-module live voice pipeline end-to-end integration test exercising real Spring Boot
 * applications ({@code edge-gateway-service}, {@code conversation-engine}, {@code
 * routing-handoff-service}) across Testcontainers (Kafka KRaft, Redis 7, PostgreSQL 16), WireMock
 * (STT, TTS, LLM, MCP servers), and live Netty WebSockets under {@code
 * ResourceLeakDetector.Level.PARANOID}.
 */
@Testcontainers
@DisplayName("Multi-Module Live Voice Pipeline End-to-End Testcontainers Suite")
class EndToEndLiveVoicePipelineIntegrationTest {

    private static final String OPERATOR_ID = "op-live-voice-gold";
    private static final String GOLD_SKILL_GROUP = "DISRUPTION_DESK_GOLD";
    private static final int SPEECH_FRAMES_PER_TURN = 12;
    private static final int SILENCE_FRAMES_PER_TURN = 26;
    private static final int FRAMES_PER_TURN = SPEECH_FRAMES_PER_TURN + SILENCE_FRAMES_PER_TURN;

    @Container
    static final KafkaContainer KAFKA =
            new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.0"));

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            LiveVoicePipelineMeshHarness.createPostgresContainer();

    private static LiveVoicePipelineWireMockStubs wireMockStubs;
    private static LiveVoicePipelineMeshHarness meshHarness;
    private static ListAppender<ILoggingEvent> leakLogAppender;
    private static Logger leakDetectorLogger;
    private static Logger rootLogger;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final WebSocketClient webSocketClient = new ReactorNettyWebSocketClient();

    @BeforeAll
    static void bootFullLiveVoiceMesh() throws Exception {
        ResourceLeakDetector.setLevel(ResourceLeakDetector.Level.PARANOID);
        System.setProperty("io.netty.leakDetection.level", "PARANOID");

        LoggerContext loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
        leakLogAppender = new ListAppender<>();
        leakLogAppender.setContext(loggerContext);
        leakLogAppender.start();

        leakDetectorLogger = loggerContext.getLogger(ResourceLeakDetector.class);
        leakDetectorLogger.addAppender(leakLogAppender);
        rootLogger = loggerContext.getLogger(Logger.ROOT_LOGGER_NAME);
        rootLogger.addAppender(leakLogAppender);

        wireMockStubs = new LiveVoicePipelineWireMockStubs();
        wireMockStubs.start();
        wireMockStubs.configureDefaultScenario();

        meshHarness = new LiveVoicePipelineMeshHarness(KAFKA, REDIS, POSTGRES);
        meshHarness.boot(wireMockStubs.aiBaseUrl(), wireMockStubs.mcpBaseUrl());
    }

    @BeforeEach
    void resetStubsAndLeakAppender() {
        wireMockStubs.configureDefaultScenario();
        if (leakLogAppender != null) {
            synchronized (leakLogAppender) {
                leakLogAppender.list.clear();
            }
        }
    }

    @AfterEach
    void assertZeroNettyByteBufLeaks() {
        System.gc();
        ByteBuf probe = Unpooled.buffer(1);
        probe.release();

        List<ILoggingEvent> events;
        synchronized (leakLogAppender) {
            events = new ArrayList<>(leakLogAppender.list);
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

    @AfterAll
    static void tearDownMesh() {
        if (meshHarness != null) {
            meshHarness.close();
        }
        if (wireMockStubs != null) {
            wireMockStubs.close();
        }
        if (leakDetectorLogger != null && leakLogAppender != null) {
            leakDetectorLogger.detachAppender(leakLogAppender);
        }
        if (rootLogger != null && leakLogAppender != null) {
            rootLogger.detachAppender(leakLogAppender);
        }
    }

    @Test
    @DisplayName(
            "executes live voice flow: Softphone -> CallStarted -> Greeting TTS -> Spoken PNR +"
                    + " Barge-In -> STT/LLM/MCP -> Transcript Assignment -> Bidirectional Operator"
                    + " Bridge")
    void executesFullLiveVoicePipelineEndToEnd() throws Exception {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);

        // 1. Register operator presence in Redis and connect Operator Console WS
        WebTestClient routingClient =
                WebTestClient.bindToServer()
                        .baseUrl("http://localhost:" + meshHarness.routingPort())
                        .build();
        routingClient
                .put()
                .uri("/api/operators/{operatorId}/presence", OPERATOR_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(
                        new OperatorPresenceRequestDto(
                                "Elena Vance", "AVAILABLE", Set.of(GOLD_SKILL_GROUP)))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(OperatorPresenceDto.class)
                .value(dto -> assertThat(dto.status()).isEqualTo("AVAILABLE"));

        Sinks.One<Void> consoleStop = Sinks.one();
        List<JsonNode> consoleFrames = new CopyOnWriteArrayList<>();
        CompletableFuture<Void> consoleWsDone = connectOperatorConsole(consoleStop, consoleFrames);

        await().atMost(Duration.ofSeconds(10))
                .untilAsserted(
                        () ->
                                assertThat(consoleFrames)
                                        .anyMatch(
                                                f ->
                                                        "CONSOLE_SNAPSHOT"
                                                                .equals(f.path("type").asText())));

        // 2. Connect Caller Softphone WS -> verify CallStarted triggers greeting TTS PCM frames
        Sinks.Many<byte[]> callerOutbound = Sinks.many().unicast().onBackpressureBuffer();
        Sinks.One<Void> callerStop = Sinks.one();
        List<String> callerControlMsgs = new CopyOnWriteArrayList<>();
        List<byte[]> callerReceivedBinary = new CopyOnWriteArrayList<>();

        CompletableFuture<Void> callerWsDone =
                connectCallerSoftphone(
                        callId,
                        callerOutbound,
                        callerStop,
                        callerControlMsgs,
                        callerReceivedBinary);

        SessionRegistryPort gatewaySessionRegistry = meshHarness.gatewaySessionRegistry();
        ConversationSessionRegistry conversationSessionRegistry =
                meshHarness.conversationSessionRegistry();
        await().atMost(Duration.ofSeconds(10))
                .untilAsserted(
                        () -> {
                            assertThat(gatewaySessionRegistry.findById(sessionId)).isPresent();
                            assertThat(conversationSessionRegistry.find(callId)).isPresent();
                            assertThat(callerReceivedBinary).hasSizeGreaterThanOrEqualTo(3);
                        });
        assertThat(callerReceivedBinary)
                .allSatisfy(
                        frame ->
                                assertThat(frame)
                                        .hasSize(LiveVoicePipelineWireMockStubs.PCM_FRAME_BYTES));
        wireMockStubs.verifyTtsCalledAtLeast(1);

        try (KafkaConsumer<String, byte[]> rawConsumer = meshHarness.createRawAudioConsumer()) {
            rawConsumer.subscribe(
                    Collections.singletonList(LiveVoicePipelineMeshHarness.TOPIC_CALLS_RAW));

            // 3. Turn 1 (Spoken PNR): 12 speech frames + 26 silence frames -> STT + NATO TTS
            streamSpokenTurn(callerOutbound);
            await().atMost(Duration.ofSeconds(15))
                    .untilAsserted(
                            () -> {
                                wireMockStubs.verifySttCalled(1);
                                wireMockStubs.verifyTtsCalledAtLeast(2);
                                assertThat(callerReceivedBinary).hasSizeGreaterThanOrEqualTo(6);
                            });

            List<LoggedRequest> sttRequests = wireMockStubs.findSttRequests();
            String firstSttPayload =
                    new String(sttRequests.getFirst().getBody(), StandardCharsets.ISO_8859_1);
            assertThat(firstSttPayload)
                    .contains("Content-Type: audio/wav")
                    .contains("RIFF")
                    .contains("WAVE");

            // 4. Turn 2 (PNR Confirmation + CRM MCP Lookup): 12 speech + 26 silence -> CRM + TTS
            streamSpokenTurn(callerOutbound);
            await().atMost(Duration.ofSeconds(15))
                    .untilAsserted(
                            () -> {
                                wireMockStubs.verifySttCalled(2);
                                wireMockStubs.verifyCrmLookupCalled("A8F9X2");
                                wireMockStubs.verifyTtsCalledAtLeast(3);
                                assertThat(callerReceivedBinary).hasSizeGreaterThanOrEqualTo(9);
                            });

            // 5. Turn 3 (Mid-Stream Barge-In + Hotel/Rebooking Finalization)
            long interruptsBeforeTurn3 = countInterruptMessages(callerControlMsgs);
            emitSpeechBurst(callerOutbound);

            await().atMost(Duration.ofSeconds(10))
                    .untilAsserted(
                            () ->
                                    assertThat(countInterruptMessages(callerControlMsgs))
                                            .isGreaterThan(interruptsBeforeTurn3));

            emitTrailingSilence(callerOutbound);

            JdbcTemplate jdbcTemplate = meshHarness.jdbcTemplate();
            CallBridgeRegistry bridgeRegistry = meshHarness.callBridgeRegistry();

            await().atMost(Duration.ofSeconds(20))
                    .untilAsserted(
                            () -> {
                                wireMockStubs.verifySttCalled(3);
                                wireMockStubs.verifyTtsCalledAtLeast(4);
                                wireMockStubs.verifyTicketFinalized("A8F9X2");
                                wireMockStubs.verifyRoutingTransferred(callId, GOLD_SKILL_GROUP);

                                Integer ticketRows =
                                        jdbcTemplate.queryForObject(
                                                "SELECT COUNT(*) FROM disruption_tickets WHERE"
                                                        + " call_id = ?",
                                                Integer.class,
                                                callId.value());
                                assertThat(ticketRows).isEqualTo(1);

                                Integer handoffRows =
                                        jdbcTemplate.queryForObject(
                                                "SELECT COUNT(*) FROM operator_handoff_logs WHERE"
                                                        + " call_id = ? AND operator_id = ?",
                                                Integer.class,
                                                callId.value(),
                                                OPERATOR_ID);
                                assertThat(handoffRows).isGreaterThanOrEqualTo(1);

                                assertThat(bridgeRegistry.getAssignedOperatorId(sessionId))
                                        .contains(OPERATOR_ID);
                                assertThat(callerReceivedBinary).hasSizeGreaterThanOrEqualTo(12);
                                assertThat(callerControlMsgs)
                                        .anyMatch(msg -> msg.contains("\"state\":\"TRANSFERRED\""));
                                assertThat(countInterruptMessages(callerControlMsgs))
                                        .isEqualTo(interruptsBeforeTurn3 + 1);
                                assertThat(consoleFrames)
                                        .anyMatch(
                                                f -> "ASSIGNMENT".equals(f.path("type").asText()));
                            });

            JsonNode assignmentMsg =
                    consoleFrames.stream()
                            .filter(f -> "ASSIGNMENT".equals(f.path("type").asText()))
                            .findFirst()
                            .orElseThrow();
            JsonNode assignment = assignmentMsg.path("assignment");
            assertThat(assignment.path("pnr").asText()).isEqualTo("A8F9X2");
            assertThat(assignment.path("passengerName").asText()).isEqualTo("Andres");
            assertThat(assignment.path("originalFlightNumber").asText()).isEqualTo("SW-104");
            assertThat(assignment.path("hotelRequired").asBoolean()).isTrue();
            assertThat(assignment.path("transcript").isArray()).isTrue();
            assertThat(assignment.path("transcript").size()).isGreaterThanOrEqualTo(6);
            assertThat(assignment.path("transcript"))
                    .anySatisfy(turn -> assertThat(turn.path("speaker").asText()).isEqualTo("BOT"))
                    .anySatisfy(
                            turn -> assertThat(turn.path("speaker").asText()).isEqualTo("CALLER"));

            String bridgeUrl = assignment.path("bridgeUrl").asText();
            assertThat(bridgeUrl)
                    .isEqualTo(
                            "ws://localhost:"
                                    + meshHarness.gatewayPort()
                                    + "/ws/operators/"
                                    + OPERATOR_ID
                                    + "/calls/"
                                    + callId
                                    + "/audio");

            // Drain all pre-bridge raw audio records for this callId before attaching the bridge
            awaitPreBridgeRawRecordCount(rawConsumer, callId, FRAMES_PER_TURN * 3);

            // 6. Connect Operator Audio WS -> bidirectional bridge + stale bot TTS preemption
            Sinks.Many<byte[]> operatorOutbound = Sinks.many().unicast().onBackpressureBuffer();
            Sinks.One<Void> operatorStop = Sinks.one();
            List<byte[]> operatorReceivedCallerAudio = new CopyOnWriteArrayList<>();

            CompletableFuture<Void> operatorAudioWsDone =
                    connectOperatorAudioBridge(
                            bridgeUrl, operatorOutbound, operatorStop, operatorReceivedCallerAudio);

            await().atMost(Duration.ofSeconds(10))
                    .untilAsserted(
                            () ->
                                    assertThat(bridgeRegistry.getConnectedSession(sessionId))
                                            .isPresent());

            // Publish stale bot TTS frame that must be preempted while bridged
            meshHarness
                    .outboundTemplate()
                    .send(
                            LiveVoicePipelineMeshHarness.TOPIC_CALLS_OUTBOUND,
                            callId.toString(),
                            new OutboundAudioChunkEnvelope(
                                    callId,
                                    99L,
                                    0L,
                                    Instant.now(),
                                    LiveVoicePipelineWireMockStubs.encodeTaggedFrame(
                                            LiveVoicePipelineWireMockStubs.STALE_BOT_TAG, 999),
                                    false))
                    .get(5, TimeUnit.SECONDS);

            int bridgeFrames = 15;
            for (int i = 1; i <= bridgeFrames; i++) {
                callerOutbound.tryEmitNext(
                        LiveVoicePipelineWireMockStubs.encodeTaggedFrame(
                                LiveVoicePipelineWireMockStubs.CALLER_BRIDGE_TAG, i));
                operatorOutbound.tryEmitNext(
                        LiveVoicePipelineWireMockStubs.encodeTaggedFrame(
                                LiveVoicePipelineWireMockStubs.OPERATOR_BRIDGE_TAG, i));
            }

            await().atMost(Duration.ofSeconds(10))
                    .untilAsserted(
                            () -> {
                                assertThat(operatorReceivedCallerAudio).hasSize(bridgeFrames);
                                assertThat(
                                                filterFramesByTag(
                                                        callerReceivedBinary,
                                                        LiveVoicePipelineWireMockStubs
                                                                .OPERATOR_BRIDGE_TAG))
                                        .hasSize(bridgeFrames);
                            });

            List<byte[]> callerReceivedOperatorAudio =
                    filterFramesByTag(
                            callerReceivedBinary,
                            LiveVoicePipelineWireMockStubs.OPERATOR_BRIDGE_TAG);
            for (int i = 0; i < bridgeFrames; i++) {
                assertThat(ByteBuffer.wrap(operatorReceivedCallerAudio.get(i)).getInt(8))
                        .isEqualTo(i + 1);
                assertThat(ByteBuffer.wrap(callerReceivedOperatorAudio.get(i)).getInt(8))
                        .isEqualTo(i + 1);
            }

            assertThat(
                            filterFramesByTag(
                                    callerReceivedBinary,
                                    LiveVoicePipelineWireMockStubs.STALE_BOT_TAG))
                    .isEmpty();

            // Confirm no post-bridge caller PCM leaked onto telephony.calls.raw
            ConsumerRecords<String, byte[]> postBridgeKafka =
                    rawConsumer.poll(Duration.ofMillis(400));
            long leakedRecords = 0;
            for (ConsumerRecord<String, byte[]> record : postBridgeKafka) {
                if (callId.toString().equals(record.key())) {
                    leakedRecords++;
                }
            }
            assertThat(leakedRecords).isZero();

            // 7. Clean disconnect -> operator audio WS closes, bridge clears, CallTerminated evicts
            callerStop.tryEmitEmpty();
            callerWsDone.get(5, TimeUnit.SECONDS);
            operatorAudioWsDone.get(5, TimeUnit.SECONDS);

            await().atMost(Duration.ofSeconds(10))
                    .untilAsserted(
                            () -> {
                                assertThat(bridgeRegistry.getAssignedOperatorId(sessionId))
                                        .isEmpty();
                                assertThat(conversationSessionRegistry.find(callId)).isEmpty();
                            });

            consoleStop.tryEmitEmpty();
            consoleWsDone.get(5, TimeUnit.SECONDS);
        }
    }

    private CompletableFuture<Void> connectOperatorConsole(
            Sinks.One<Void> consoleStop, List<JsonNode> consoleFrames) {
        return webSocketClient
                .execute(
                        URI.create(
                                "ws://localhost:"
                                        + meshHarness.routingPort()
                                        + "/ws/operators/"
                                        + OPERATOR_ID),
                        session -> {
                            Mono<Void> receive =
                                    session.receive()
                                            .doOnNext(
                                                    msg -> {
                                                        if (msg.getType()
                                                                == WebSocketMessage.Type.TEXT) {
                                                            try {
                                                                consoleFrames.add(
                                                                        objectMapper.readTree(
                                                                                msg
                                                                                        .getPayloadAsText()));
                                                            } catch (Exception ex) {
                                                                throw new IllegalStateException(ex);
                                                            }
                                                        }
                                                    })
                                            .then();
                            return Mono.when(consoleStop.asMono().then(session.close()), receive);
                        })
                .toFuture();
    }

    private CompletableFuture<Void> connectCallerSoftphone(
            CallId callId,
            Sinks.Many<byte[]> callerOutbound,
            Sinks.One<Void> callerStop,
            List<String> callerControlMsgs,
            List<byte[]> callerReceivedBinary) {
        return webSocketClient
                .execute(
                        URI.create(
                                "ws://localhost:"
                                        + meshHarness.gatewayPort()
                                        + "/ws/calls/"
                                        + callId
                                        + "/audio"),
                        session -> {
                            Mono<Void> send =
                                    session.send(
                                                    callerOutbound
                                                            .asFlux()
                                                            .takeUntilOther(callerStop.asMono())
                                                            .map(
                                                                    bytes ->
                                                                            session.binaryMessage(
                                                                                    f ->
                                                                                            f.wrap(
                                                                                                    bytes))))
                                            .then(session.close());
                            Mono<Void> receive =
                                    session.receive()
                                            .doOnNext(
                                                    msg -> {
                                                        if (msg.getType()
                                                                == WebSocketMessage.Type.TEXT) {
                                                            callerControlMsgs.add(
                                                                    msg.getPayloadAsText());
                                                        } else if (msg.getType()
                                                                == WebSocketMessage.Type.BINARY) {
                                                            DataBuffer buf = msg.getPayload();
                                                            byte[] bytes =
                                                                    new byte
                                                                            [buf
                                                                                    .readableByteCount()];
                                                            buf.read(bytes);
                                                            callerReceivedBinary.add(bytes);
                                                        }
                                                    })
                                            .then();
                            return Mono.when(send, receive);
                        })
                .toFuture();
    }

    private CompletableFuture<Void> connectOperatorAudioBridge(
            String bridgeUrl,
            Sinks.Many<byte[]> operatorOutbound,
            Sinks.One<Void> operatorStop,
            List<byte[]> operatorReceivedCallerAudio) {
        return webSocketClient
                .execute(
                        URI.create(bridgeUrl),
                        session -> {
                            Mono<Void> send =
                                    session.send(
                                                    operatorOutbound
                                                            .asFlux()
                                                            .takeUntilOther(operatorStop.asMono())
                                                            .map(
                                                                    bytes ->
                                                                            session.binaryMessage(
                                                                                    f ->
                                                                                            f.wrap(
                                                                                                    bytes))))
                                            .then(session.close());
                            Mono<Void> receive =
                                    session.receive()
                                            .filter(
                                                    msg ->
                                                            msg.getType()
                                                                    == WebSocketMessage.Type.BINARY)
                                            .doOnNext(
                                                    msg -> {
                                                        DataBuffer buf = msg.getPayload();
                                                        byte[] bytes =
                                                                new byte[buf.readableByteCount()];
                                                        buf.read(bytes);
                                                        operatorReceivedCallerAudio.add(bytes);
                                                    })
                                            .then()
                                            .doFinally(sig -> operatorStop.tryEmitEmpty());
                            return Mono.when(send, receive);
                        })
                .toFuture();
    }

    private static void streamSpokenTurn(Sinks.Many<byte[]> callerOutbound) {
        emitSpeechBurst(callerOutbound);
        emitTrailingSilence(callerOutbound);
    }

    private static void emitSpeechBurst(Sinks.Many<byte[]> callerOutbound) {
        byte[] speech = LiveVoicePipelineWireMockStubs.generateSpeechBurstFrame((short) 12000);
        for (int i = 0; i < SPEECH_FRAMES_PER_TURN; i++) {
            callerOutbound.tryEmitNext(speech);
        }
    }

    private static void emitTrailingSilence(Sinks.Many<byte[]> callerOutbound) {
        byte[] silence = LiveVoicePipelineWireMockStubs.generateSilenceFrame();
        for (int i = 0; i < SILENCE_FRAMES_PER_TURN; i++) {
            callerOutbound.tryEmitNext(silence);
        }
    }

    private static long countInterruptMessages(List<String> controlMsgs) {
        return controlMsgs.stream().filter(msg -> msg.contains("\"op\":\"INTERRUPT\"")).count();
    }

    private static List<byte[]> filterFramesByTag(List<byte[]> frames, int expectedTag) {
        return frames.stream()
                .filter(
                        frame ->
                                frame.length >= 12
                                        && ByteBuffer.wrap(frame).getInt(0) == expectedTag)
                .toList();
    }

    private static void awaitPreBridgeRawRecordCount(
            KafkaConsumer<String, byte[]> rawConsumer, CallId callId, int expectedCount) {
        List<ConsumerRecord<String, byte[]>> matched = new ArrayList<>();
        await().atMost(Duration.ofSeconds(10))
                .untilAsserted(
                        () -> {
                            ConsumerRecords<String, byte[]> polled =
                                    rawConsumer.poll(Duration.ofMillis(200));
                            for (ConsumerRecord<String, byte[]> record : polled) {
                                if (callId.toString().equals(record.key())) {
                                    matched.add(record);
                                }
                            }
                            assertThat(matched).hasSize(expectedCount);
                        });
    }
}
