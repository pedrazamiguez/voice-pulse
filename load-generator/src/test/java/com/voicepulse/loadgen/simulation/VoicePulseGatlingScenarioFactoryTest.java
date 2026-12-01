package com.voicepulse.loadgen.simulation;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.loadgen.domain.model.AudioFrameSchedule;
import com.voicepulse.loadgen.domain.model.LoadProfilePreset;
import com.voicepulse.loadgen.domain.model.LoadTestConfig;
import com.voicepulse.loadgen.domain.model.SloBudget;
import com.voicepulse.loadgen.domain.service.SyntheticPcmFrameGenerator;
import io.gatling.core.Predef$;
import io.gatling.core.config.GatlingConfiguration$;
import io.gatling.javaapi.core.Assertion;
import io.gatling.javaapi.core.OpenInjectionStep;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.http.HttpProtocolBuilder;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("VoicePulseGatlingScenarioFactory Tests")
class VoicePulseGatlingScenarioFactoryTest {

    @BeforeAll
    static void initGatlingConfiguration() {
        if (Predef$.MODULE$._configuration() == null) {
            Predef$.MODULE$._configuration_$eq(GatlingConfiguration$.MODULE$.load());
        }
    }

    private final VoicePulseGatlingScenarioFactory factory =
            new VoicePulseGatlingScenarioFactory(new SyntheticPcmFrameGenerator());

    @Test
    @DisplayName("Constructs protocol, scenario, injection, and 5 assertions in kafka mode")
    void buildsGatlingComponentsInKafkaMode() {
        LoadTestConfig config = createConfig(false);

        HttpProtocolBuilder protocol = factory.buildProtocol(config);
        ScenarioBuilder scenario = factory.buildScenario(config);
        OpenInjectionStep injection = factory.buildInjectionStep(config);
        List<Assertion> assertions = factory.buildAssertions(config);

        assertThat(protocol).isNotNull();
        assertThat(scenario).isNotNull();
        assertThat(injection).isNotNull();
        assertThat(assertions).hasSize(5);
    }

    @Test
    @DisplayName("Constructs protocol, scenario, injection, and 5 assertions in loopback echo mode")
    void buildsGatlingComponentsInLoopbackEchoMode() {
        LoadTestConfig config = createConfig(true);

        HttpProtocolBuilder protocol = factory.buildProtocol(config);
        ScenarioBuilder scenario = factory.buildScenario(config);
        OpenInjectionStep injection = factory.buildInjectionStep(config);
        List<Assertion> assertions = factory.buildAssertions(config);

        assertThat(protocol).isNotNull();
        assertThat(scenario).isNotNull();
        assertThat(injection).isNotNull();
        assertThat(assertions).hasSize(5);
    }

    private LoadTestConfig createConfig(boolean awaitEcho) {
        return new LoadTestConfig(
                new LoadProfilePreset.Smoke(),
                "localhost",
                8080,
                false,
                200,
                Duration.ofSeconds(10),
                Duration.ofSeconds(5),
                20,
                awaitEcho,
                Duration.ofSeconds(2),
                new AudioFrameSchedule(50, 30),
                new SloBudget(99.0, 10L, 150, 300, 1000));
    }
}
