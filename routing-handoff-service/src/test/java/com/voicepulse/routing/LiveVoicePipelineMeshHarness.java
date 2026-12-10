package com.voicepulse.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.voicepulse.conversation.ConversationEngineApplication;
import com.voicepulse.conversation.application.registry.ConversationSessionRegistry;
import com.voicepulse.gateway.EdgeGatewayApplication;
import com.voicepulse.gateway.domain.ports.outbound.SessionRegistryPort;
import com.voicepulse.gateway.infrastructure.ws.CallBridgeRegistry;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import com.voicepulse.shared.infrastructure.kafka.serializer.OutboundAudioChunkEnvelopeSerializer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.reactive.context.ReactiveWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Top-level multi-module Spring Boot and Testcontainers mesh lifecycle harness for {@link
 * EndToEndLiveVoicePipelineIntegrationTest}.
 */
final class LiveVoicePipelineMeshHarness implements AutoCloseable {

    static final String TOPIC_CALLS_RAW = "telephony.calls.raw";
    static final String TOPIC_CALLS_CONTROL = "telephony.calls.control";
    static final String TOPIC_CALLS_OUTBOUND = "telephony.calls.outbound";
    static final String TOPIC_TICKETS_INTENT = "telephony.tickets.intent";
    static final String TOPIC_CALLS_DLQ = "telephony.calls.dlq";

    private static final String NON_DATA_AUTOCONFIG_EXCLUDE =
            "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.jdbc.JdbcRepositoriesAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.redis.RedisReactiveAutoConfiguration";

    private final KafkaContainer kafka;
    private final GenericContainer<?> redis;
    private final PostgreSQLContainer<?> postgres;

    private ConfigurableApplicationContext gatewayContext;
    private ConfigurableApplicationContext conversationContext;
    private ConfigurableApplicationContext routingContext;
    private DefaultKafkaProducerFactory<String, OutboundAudioChunkEnvelope> outboundProducerFactory;
    private KafkaTemplate<String, OutboundAudioChunkEnvelope> outboundTemplate;
    private int gatewayPort;
    private int routingPort;

    LiveVoicePipelineMeshHarness(
            KafkaContainer kafka, GenericContainer<?> redis, PostgreSQLContainer<?> postgres) {
        this.kafka = kafka;
        this.redis = redis;
        this.postgres = postgres;
    }

    static PostgreSQLContainer<?> createPostgresContainer() {
        return new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
                .withDatabaseName("voicepulse")
                .withUsername("voicepulse")
                .withPassword("voicepulse")
                .withCopyFileToContainer(
                        MountableFile.forHostPath(resolveInitDbSqlPath()),
                        "/docker-entrypoint-initdb.d/init-db.sql");
    }

    void boot(String aiBaseUrl, String mcpBaseUrl) throws Exception {
        createTopics();
        bootEdgeGateway();
        bootConversationEngine(aiBaseUrl, mcpBaseUrl);
        bootRoutingHandoff();

        waitForKafkaListeners(gatewayContext);
        waitForKafkaListeners(conversationContext);
        waitForKafkaListeners(routingContext);

        outboundProducerFactory =
                new DefaultKafkaProducerFactory<>(
                        Map.of(
                                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,
                                kafka.getBootstrapServers()),
                        new StringSerializer(),
                        new OutboundAudioChunkEnvelopeSerializer());
        outboundTemplate = new KafkaTemplate<>(outboundProducerFactory);
    }

    int gatewayPort() {
        return gatewayPort;
    }

    int routingPort() {
        return routingPort;
    }

    SessionRegistryPort gatewaySessionRegistry() {
        return gatewayContext.getBean(SessionRegistryPort.class);
    }

    CallBridgeRegistry callBridgeRegistry() {
        return gatewayContext.getBean(CallBridgeRegistry.class);
    }

    ConversationSessionRegistry conversationSessionRegistry() {
        return conversationContext.getBean(ConversationSessionRegistry.class);
    }

    JdbcTemplate jdbcTemplate() {
        return routingContext.getBean(JdbcTemplate.class);
    }

    KafkaTemplate<String, OutboundAudioChunkEnvelope> outboundTemplate() {
        return outboundTemplate;
    }

    KafkaConsumer<String, byte[]> createRawAudioConsumer() {
        return new KafkaConsumer<>(
                Map.of(
                        ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                        kafka.getBootstrapServers(),
                        ConsumerConfig.GROUP_ID_CONFIG,
                        "e2e-live-voice-raw-audit-" + UUID.randomUUID(),
                        ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,
                        "earliest"),
                new StringDeserializer(),
                new ByteArrayDeserializer());
    }

    @Override
    public void close() {
        if (outboundProducerFactory != null) {
            outboundProducerFactory.destroy();
        }
        if (routingContext != null) {
            routingContext.close();
        }
        if (conversationContext != null) {
            conversationContext.close();
        }
        if (gatewayContext != null) {
            gatewayContext.close();
        }
    }

    private void createTopics() throws Exception {
        try (AdminClient admin =
                AdminClient.create(
                        Map.of(
                                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,
                                kafka.getBootstrapServers()))) {
            admin.createTopics(
                            List.of(
                                    new NewTopic(TOPIC_CALLS_RAW, 1, (short) 1),
                                    new NewTopic(TOPIC_CALLS_CONTROL, 1, (short) 1),
                                    new NewTopic(TOPIC_CALLS_OUTBOUND, 1, (short) 1),
                                    new NewTopic(TOPIC_TICKETS_INTENT, 1, (short) 1),
                                    new NewTopic(TOPIC_CALLS_DLQ, 1, (short) 1)))
                    .all()
                    .get(15, TimeUnit.SECONDS);
        }
    }

    private void bootEdgeGateway() {
        gatewayContext =
                new SpringApplicationBuilder(EdgeGatewayApplication.class)
                        .web(WebApplicationType.REACTIVE)
                        .run(
                                "--server.port=0",
                                "--spring.application.name=edge-gateway-live-e2e",
                                "--spring.kafka.bootstrap-servers=" + kafka.getBootstrapServers(),
                                "--spring.autoconfigure.exclude=" + NON_DATA_AUTOCONFIG_EXCLUDE,
                                "--voicepulse.gateway.audio-publisher=kafka",
                                "--voicepulse.gateway.observability.gateway-id=gw-live-e2e-01",
                                "--voicepulse.gateway.tracing.enabled=false",
                                "--voicepulse.gateway.tracing.audio-frame-sample-interval=50",
                                "--voicepulse.gateway.tracing.slow-span-threshold=100ms",
                                "--voicepulse.gateway.bridge.outbound-buffer-capacity=8192",
                                "--voicepulse.gateway.bridge.initial-capacity=256",
                                "--voicepulse.gateway.handoff.completion-drain-ms=500",
                                "--voicepulse.gateway.session-registry.outbound-buffer-capacity=512",
                                "--voicepulse.gateway.session-registry.initial-capacity=1024",
                                "--voicepulse.gateway.netty.worker-threads=2",
                                "--voicepulse.gateway.netty.direct-arenas=2",
                                "--voicepulse.gateway.netty.heap-arenas=1",
                                "--voicepulse.gateway.netty.page-size=8192",
                                "--voicepulse.gateway.netty.max-order=9",
                                "--voicepulse.gateway.netty.small-cache-size=256",
                                "--voicepulse.gateway.netty.normal-cache-size=64",
                                "--voicepulse.gateway.netty.so-backlog=1024",
                                "--voicepulse.gateway.netty.write-buffer-low-water-mark=32768",
                                "--voicepulse.gateway.netty.write-buffer-high-water-mark=65536",
                                "--voicepulse.gateway.kafka.topic=" + TOPIC_CALLS_RAW,
                                "--voicepulse.gateway.kafka.control-topic=" + TOPIC_CALLS_CONTROL,
                                "--voicepulse.gateway.kafka.outbound-topic=" + TOPIC_CALLS_OUTBOUND,
                                "--voicepulse.gateway.kafka.echo-on-ack=false",
                                "--voicepulse.gateway.kafka.control-producer.acks=all",
                                "--voicepulse.gateway.kafka.control-producer.enable-idempotence=true",
                                "--voicepulse.gateway.kafka.control-producer.send-timeout=5s",
                                "--voicepulse.gateway.kafka.consumer-group=edge-gateway-live-e2e-ctrl",
                                "--voicepulse.gateway.kafka.send-timeout=5s",
                                "--voicepulse.gateway.kafka.buffer-memory=33554432",
                                "--voicepulse.gateway.kafka.max-block-timeout=5s",
                                "--voicepulse.gateway.kafka.batch-size=65536",
                                "--voicepulse.gateway.kafka.linger=5ms",
                                "--voicepulse.gateway.kafka.compression-type=lz4",
                                "--voicepulse.gateway.kafka.acks=1",
                                "--voicepulse.gateway.kafka.control-consumer-concurrency=1",
                                "--voicepulse.gateway.kafka.outbound-consumer.consumer-group=edge-gateway-live-e2e-out",
                                "--voicepulse.gateway.kafka.outbound-consumer.concurrency=1");

        gatewayPort =
                ((ReactiveWebServerApplicationContext) gatewayContext).getWebServer().getPort();
    }

    private void bootConversationEngine(String aiBaseUrl, String mcpBaseUrl) {
        conversationContext =
                new SpringApplicationBuilder(ConversationEngineApplication.class)
                        .web(WebApplicationType.REACTIVE)
                        .run(
                                "--server.port=0",
                                "--spring.application.name=conversation-engine-live-e2e",
                                "--spring.kafka.bootstrap-servers=" + kafka.getBootstrapServers(),
                                "--spring.autoconfigure.exclude=" + NON_DATA_AUTOCONFIG_EXCLUDE,
                                "--voicepulse.kafka.topics.raw.name=" + TOPIC_CALLS_RAW,
                                "--voicepulse.kafka.topics.raw.partitions=1",
                                "--voicepulse.kafka.topics.raw.replication-factor=1",
                                "--voicepulse.kafka.topics.raw.retention=1h",
                                "--voicepulse.kafka.topics.raw.segment-bytes=52428800",
                                "--voicepulse.kafka.topics.control.name=" + TOPIC_CALLS_CONTROL,
                                "--voicepulse.kafka.topics.control.partitions=1",
                                "--voicepulse.kafka.topics.control.replication-factor=1",
                                "--voicepulse.kafka.topics.control.retention=1h",
                                "--voicepulse.kafka.topics.outbound.name=" + TOPIC_CALLS_OUTBOUND,
                                "--voicepulse.kafka.topics.outbound.partitions=1",
                                "--voicepulse.kafka.topics.outbound.replication-factor=1",
                                "--voicepulse.kafka.topics.outbound.retention=1h",
                                "--voicepulse.kafka.topics.outbound.segment-bytes=52428800",
                                "--voicepulse.kafka.topics.tickets-intent.name="
                                        + TOPIC_TICKETS_INTENT,
                                "--voicepulse.kafka.topics.tickets-intent.partitions=1",
                                "--voicepulse.kafka.topics.tickets-intent.replication-factor=1",
                                "--voicepulse.kafka.topics.tickets-intent.retention=168h",
                                "--voicepulse.kafka.topics.dlq.name=" + TOPIC_CALLS_DLQ,
                                "--voicepulse.kafka.topics.dlq.partitions=1",
                                "--voicepulse.kafka.topics.dlq.replication-factor=1",
                                "--voicepulse.kafka.topics.dlq.retention=336h",
                                "--voicepulse.conversation.kafka.enabled=true",
                                "--voicepulse.conversation.kafka.consumer-group=conv-live-e2e-workers",
                                "--voicepulse.conversation.kafka.concurrency=1",
                                "--voicepulse.conversation.kafka.auto-offset-reset=earliest",
                                "--voicepulse.conversation.kafka.worker-pool-size=4",
                                "--voicepulse.conversation.kafka.consumer-max-poll-records=250",
                                "--voicepulse.conversation.kafka.consumer-fetch-min-bytes=1024",
                                "--voicepulse.conversation.kafka.consumer-fetch-max-wait=25ms",
                                "--voicepulse.conversation.kafka.control-consumer.consumer-group=conv-live-e2e-ctrl",
                                "--voicepulse.conversation.kafka.control-consumer.concurrency=1",
                                "--voicepulse.conversation.kafka.control-consumer.auto-offset-reset=earliest",
                                "--voicepulse.conversation.kafka.producer.batch-size=32768",
                                "--voicepulse.conversation.kafka.producer.linger=5ms",
                                "--voicepulse.conversation.kafka.producer.buffer-memory=33554432",
                                "--voicepulse.conversation.kafka.producer.compression-type=lz4",
                                "--voicepulse.conversation.kafka.producer.acks=all",
                                "--voicepulse.conversation.kafka.producer.enable-idempotence=true",
                                "--voicepulse.conversation.worker.backpressure.queue-capacity=1024",
                                "--voicepulse.conversation.worker.backpressure.offer-timeout=25ms",
                                "--voicepulse.conversation.worker.backpressure.high-watermark-percent=80",
                                "--voicepulse.conversation.worker.backpressure.low-watermark-percent=40",
                                "--voicepulse.conversation.mcp.crm-base-url=" + mcpBaseUrl,
                                "--voicepulse.conversation.mcp.ticket-base-url=" + mcpBaseUrl,
                                "--voicepulse.conversation.mcp.routing-base-url=" + mcpBaseUrl,
                                "--voicepulse.conversation.mcp.connect-timeout=2s",
                                "--voicepulse.conversation.mcp.request-timeout=5s",
                                "--voicepulse.conversation.ai.mode=live",
                                "--voicepulse.conversation.ai.endpoint-url="
                                        + aiBaseUrl
                                        + "/v1/chat/completions",
                                "--voicepulse.conversation.ai.model=llama3.1",
                                "--voicepulse.conversation.ai.timeout=5s",
                                "--voicepulse.conversation.ai.api-key=test-e2e-key",
                                "--voicepulse.conversation.ai.mock.min-latency=0ms",
                                "--voicepulse.conversation.ai.mock.max-latency=0ms",
                                "--voicepulse.conversation.ai.mock.trigger-on-vad-turn-boundary=false",
                                "--voicepulse.conversation.barge-in.greeting-grace-period=0ms",
                                "--voicepulse.conversation.barge-in.min-consecutive-speech-frames=5",
                                "--voicepulse.conversation.barge-in.min-energy-threshold=500.0",
                                "--voicepulse.conversation.stt.mode=live",
                                "--voicepulse.conversation.stt.endpoint-url="
                                        + aiBaseUrl
                                        + "/v1/audio/transcriptions",
                                "--voicepulse.conversation.stt.model=Systran/faster-whisper-small",
                                "--voicepulse.conversation.stt.language=en",
                                "--voicepulse.conversation.stt.timeout=5s",
                                "--voicepulse.conversation.stt.api-key=test-e2e-key",
                                "--voicepulse.conversation.stt.mock-transcript=",
                                "--voicepulse.conversation.stt.buffer.min-speech-energy-threshold=500.0",
                                "--voicepulse.conversation.stt.buffer.min-speech-frames=2",
                                "--voicepulse.conversation.stt.buffer.max-utterance-duration=15s",
                                "--voicepulse.conversation.stt.buffer.max-inter-word-silence=500ms",
                                "--voicepulse.conversation.tts.mode=live",
                                "--voicepulse.conversation.tts.endpoint-url="
                                        + aiBaseUrl
                                        + "/v1/audio/speech",
                                "--voicepulse.conversation.tts.model=kokoro",
                                "--voicepulse.conversation.tts.voice=af_heart",
                                "--voicepulse.conversation.tts.response-format=pcm",
                                "--voicepulse.conversation.tts.source-sample-rate-hz=16000",
                                "--voicepulse.conversation.tts.timeout=5s",
                                "--voicepulse.conversation.tts.api-key=test-e2e-key",
                                "--voicepulse.conversation.tracing.enabled=false",
                                "--voicepulse.conversation.tracing.audio-frame-sample-interval=50",
                                "--voicepulse.conversation.tracing.slow-span-threshold=100ms");
    }

    private void bootRoutingHandoff() {
        routingContext =
                new SpringApplicationBuilder(RoutingHandoffApplication.class)
                        .web(WebApplicationType.REACTIVE)
                        .run(
                                "--server.port=0",
                                "--spring.application.name=routing-handoff-live-e2e",
                                "--spring.kafka.bootstrap-servers=" + kafka.getBootstrapServers(),
                                "--spring.data.redis.host=" + redis.getHost(),
                                "--spring.data.redis.port=" + redis.getFirstMappedPort(),
                                "--spring.datasource.url=" + postgres.getJdbcUrl(),
                                "--spring.datasource.username=" + postgres.getUsername(),
                                "--spring.datasource.password=" + postgres.getPassword(),
                                "--spring.datasource.driver-class-name="
                                        + postgres.getDriverClassName(),
                                "--voicepulse.routing.tracing.enabled=false",
                                "--voicepulse.routing.persistence.enabled=true",
                                "--voicepulse.routing.redis.enabled=true",
                                "--voicepulse.routing.kafka.enabled=true",
                                "--voicepulse.routing.kafka.concurrency=1",
                                "--voicepulse.routing.kafka.auto-offset-reset=earliest",
                                "--voicepulse.routing.kafka.topics.ticket-intent.partitions=1",
                                "--voicepulse.routing.kafka.topics.call-control.partitions=1",
                                "--voicepulse.routing.kafka.topics.dlq.partitions=1",
                                "--voicepulse.routing.console.gateway-ws-base-url=ws://localhost:"
                                        + gatewayPort);

        routingPort =
                ((ReactiveWebServerApplicationContext) routingContext).getWebServer().getPort();
    }

    private static void waitForKafkaListeners(ConfigurableApplicationContext ctx) {
        KafkaListenerEndpointRegistry registry = ctx.getBean(KafkaListenerEndpointRegistry.class);
        await().atMost(Duration.ofSeconds(20))
                .untilAsserted(
                        () ->
                                assertThat(registry.getListenerContainers())
                                        .isNotEmpty()
                                        .allSatisfy(
                                                container -> {
                                                    assertThat(container.isRunning()).isTrue();
                                                    assertThat(container.getAssignedPartitions())
                                                            .isNotEmpty();
                                                }));
    }

    private static Path resolveInitDbSqlPath() {
        Path direct = Path.of("config/postgres/init-db.sql");
        if (Files.exists(direct)) {
            return direct;
        }
        Path parent = Path.of("../config/postgres/init-db.sql");
        if (Files.exists(parent)) {
            return parent;
        }
        throw new IllegalStateException("Could not locate config/postgres/init-db.sql");
    }
}
