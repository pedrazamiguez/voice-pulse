package com.voicepulse.loadgen.simulation;

import static io.gatling.javaapi.core.CoreDsl.bodyBytes;
import static io.gatling.javaapi.core.CoreDsl.global;
import static io.gatling.javaapi.core.CoreDsl.pace;
import static io.gatling.javaapi.core.CoreDsl.rampUsers;
import static io.gatling.javaapi.core.CoreDsl.scenario;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.ws;

import com.voicepulse.loadgen.domain.model.AudioFrameSchedule;
import com.voicepulse.loadgen.domain.model.LoadTestConfig;
import com.voicepulse.loadgen.domain.model.PcmFrameKind;
import com.voicepulse.loadgen.domain.model.SloBudget;
import com.voicepulse.loadgen.domain.ports.inbound.GenerateSyntheticAudioUseCase;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallSessionId;
import io.gatling.javaapi.core.Assertion;
import io.gatling.javaapi.core.OpenInjectionStep;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.http.HttpProtocolBuilder;
import io.gatling.javaapi.http.WsSendBinaryActionBuilder;
import java.time.Duration;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Assembles Gatling HTTP/WebSocket protocol, scenario, open-workload injection, and global SLO
 * assertions from a validated {@link LoadTestConfig}.
 *
 * <p>Pre-allocates immutable 640-byte speech and silence PCM buffers once at construction time so
 * 10,000 concurrent virtual callers stream frames with zero hot-loop heap allocation.
 */
public final class VoicePulseGatlingScenarioFactory {

    private final GenerateSyntheticAudioUseCase audioUseCase;
    private final byte[] speechBurstBytes;
    private final byte[] silenceFloorBytes;
    private final int expectedFrameSizeBytes;

    public VoicePulseGatlingScenarioFactory(GenerateSyntheticAudioUseCase audioUseCase) {
        this.audioUseCase = Objects.requireNonNull(audioUseCase, "audioUseCase must not be null");
        this.speechBurstBytes =
                audioUseCase
                        .generateFrame(PcmFrameKind.SPEECH_BURST, AudioFormat.PCM_16KHZ_MONO, 20)
                        .pcmBytes();
        this.silenceFloorBytes =
                audioUseCase
                        .generateFrame(PcmFrameKind.SILENCE_FLOOR, AudioFormat.PCM_16KHZ_MONO, 20)
                        .pcmBytes();
        this.expectedFrameSizeBytes = AudioFormat.PCM_16KHZ_MONO.frameSizeBytes(20);
    }

    /** Builds the Gatling HTTP/WebSocket protocol with silent reconnects disabled. */
    public HttpProtocolBuilder buildProtocol(LoadTestConfig config) {
        Objects.requireNonNull(config, "config must not be null");
        return http.baseUrl(config.httpBaseUrl())
                .wsBaseUrl(config.wsBaseUrl())
                .wsMaxReconnects(0)
                .wsUnmatchedInboundMessageBufferSize(16);
    }

    /** Builds the WebSocket PCM streaming scenario for the configured load profile. */
    public ScenarioBuilder buildScenario(LoadTestConfig config) {
        Objects.requireNonNull(config, "config must not be null");
        Iterator<Map<String, Object>> callIdFeeder =
                Stream.generate(
                                () ->
                                        Map.<String, Object>of(
                                                "callId", CallSessionId.generate().toString()))
                        .iterator();

        WsSendBinaryActionBuilder sendFrameAction = buildSendFrameAction(config);

        return scenario("VoicePulse WebSocket PCM Load (" + config.preset().profileKey() + ")")
                .feed(callIdFeeder)
                .exec(ws("Connect Call Audio").connect("/ws/calls/#{callId}/audio"))
                .repeat(config.framesPerCall(), "frameSeq")
                .on(pace(Duration.ofMillis(config.frameIntervalMs())).exec(sendFrameAction))
                .exec(ws("Close Call Audio").close());
    }

    /** Builds the open-workload user ramp injection step. */
    public OpenInjectionStep buildInjectionStep(LoadTestConfig config) {
        Objects.requireNonNull(config, "config must not be null");
        return rampUsers(config.concurrentCallers()).during(config.rampDuration());
    }

    /** Builds the 5 global Gatling SLO assertions enforced at simulation completion. */
    public List<Assertion> buildAssertions(LoadTestConfig config) {
        Objects.requireNonNull(config, "config must not be null");
        SloBudget slo = config.sloBudget();
        return List.of(
                global().successfulRequests().percent().gte(slo.minSuccessRatePercent()),
                global().failedRequests().count().lte(slo.maxFailedRequests()),
                global().responseTime().percentile(95.0).lte(slo.p95ResponseTimeMs()),
                global().responseTime().percentile(99.0).lte(slo.p99ResponseTimeMs()),
                global().responseTime().max().lte(slo.maxResponseTimeMs()));
    }

    private WsSendBinaryActionBuilder buildSendFrameAction(LoadTestConfig config) {
        WsSendBinaryActionBuilder baseSend =
                ws("Send PCM Frame")
                        .sendBytes(
                                session ->
                                        selectPcmBytes(
                                                session.getInt("frameSeq"),
                                                config.audioSchedule()));

        if (!config.awaitEcho()) {
            return baseSend;
        }

        return baseSend.await(config.echoTimeout())
                .on(
                        ws.checkBinaryMessage("Verify Echo PCM Frame")
                                .check(
                                        bodyBytes()
                                                .transform(bytes -> bytes.length)
                                                .is(expectedFrameSizeBytes)));
    }

    private byte[] selectPcmBytes(int sequenceNumber, AudioFrameSchedule schedule) {
        PcmFrameKind kind = audioUseCase.selectFrameKind(sequenceNumber, schedule);
        return kind == PcmFrameKind.SPEECH_BURST ? speechBurstBytes : silenceFloorBytes;
    }
}
