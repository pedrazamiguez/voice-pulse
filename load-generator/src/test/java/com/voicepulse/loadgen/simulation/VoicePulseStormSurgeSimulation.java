package com.voicepulse.loadgen.simulation;

import com.voicepulse.loadgen.domain.model.LoadTestConfig;
import com.voicepulse.loadgen.domain.ports.inbound.BuildLoadPlanUseCase;
import com.voicepulse.loadgen.domain.ports.inbound.GenerateSyntheticAudioUseCase;
import com.voicepulse.loadgen.domain.service.LoadPlanService;
import com.voicepulse.loadgen.domain.service.SyntheticPcmFrameGenerator;
import com.voicepulse.loadgen.infrastructure.config.PropertiesLoadConfigAdapter;
import io.gatling.javaapi.core.Assertion;
import io.gatling.javaapi.core.OpenInjectionStep;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;
import java.util.List;
import lombok.extern.slf4j.Slf4j;

/**
 * Gatling {@link Simulation} executing up to 10,000 concurrent synthetic WebSocket callers against
 * {@code edge-gateway-service}.
 */
@Slf4j
public final class VoicePulseStormSurgeSimulation extends Simulation {

    {
        BuildLoadPlanUseCase loadPlanUseCase =
                new LoadPlanService(new PropertiesLoadConfigAdapter());
        LoadTestConfig config = loadPlanUseCase.buildLoadPlan();

        GenerateSyntheticAudioUseCase audioUseCase = new SyntheticPcmFrameGenerator();
        VoicePulseGatlingScenarioFactory factory =
                new VoicePulseGatlingScenarioFactory(audioUseCase);

        HttpProtocolBuilder protocol = factory.buildProtocol(config);
        ScenarioBuilder scenario = factory.buildScenario(config);
        OpenInjectionStep injection = factory.buildInjectionStep(config);
        List<Assertion> assertions = factory.buildAssertions(config);

        log.info(
                "Starting Gatling simulation: profile={}, target={}, callers={}, ramp={},"
                        + " duration={}, awaitEcho={}",
                config.preset().profileKey(),
                config.wsBaseUrl(),
                config.concurrentCallers(),
                config.rampDuration(),
                config.callDuration(),
                config.awaitEcho());

        setUp(scenario.injectOpen(injection)).protocols(protocol).assertions(assertions);
    }
}
