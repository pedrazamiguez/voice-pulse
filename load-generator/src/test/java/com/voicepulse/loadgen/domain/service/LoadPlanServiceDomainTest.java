package com.voicepulse.loadgen.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.voicepulse.loadgen.domain.model.LoadProfilePreset;
import com.voicepulse.loadgen.domain.model.LoadTestConfig;
import com.voicepulse.loadgen.domain.ports.outbound.LoadConfigSourcePort;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("LoadPlanService Domain Tests")
class LoadPlanServiceDomainTest {

    @Mock private LoadConfigSourcePort configSource;

    @InjectMocks private LoadPlanService loadPlanService;

    @Test
    @DisplayName("Resolves smoke profile with default values")
    void resolvesSmokeProfile() {
        stubCommonProperties("smoke", "false");
        stubProfileProperties("smoke", "200", "10", "5", "99.0", "10", "150", "300", "1000");

        LoadTestConfig config = loadPlanService.buildLoadPlan();

        assertThat(config.preset()).isInstanceOf(LoadProfilePreset.Smoke.class);
        assertThat(config.gatewayHost()).isEqualTo("localhost");
        assertThat(config.gatewayPort()).isEqualTo(8080);
        assertThat(config.tlsEnabled()).isFalse();
        assertThat(config.concurrentCallers()).isEqualTo(200);
        assertThat(config.rampDuration()).isEqualTo(Duration.ofSeconds(10));
        assertThat(config.callDuration()).isEqualTo(Duration.ofSeconds(5));
        assertThat(config.frameIntervalMs()).isEqualTo(20);
        assertThat(config.awaitEcho()).isFalse();
        assertThat(config.echoTimeout()).isEqualTo(Duration.ofMillis(2000));
        assertThat(config.sloBudget().p95ResponseTimeMs()).isEqualTo(150);
    }

    @Test
    @DisplayName("Resolves storm_surge profile and applies explicit override keys")
    void resolvesStormSurgeProfileWithOverrides() {
        stubCommonProperties("storm_surge", "true");
        stubProfileProperties("storm_surge", null, "60", "30", "99.5", "500", "200", "400", "2000");
        when(configSource.findRawValue("voicepulse.load.concurrent-callers"))
                .thenReturn(Optional.of("5000"));
        when(configSource.requireRawValue("voicepulse.load.concurrent-callers")).thenReturn("5000");

        LoadTestConfig config = loadPlanService.buildLoadPlan();

        assertThat(config.preset()).isInstanceOf(LoadProfilePreset.StormSurge.class);
        assertThat(config.concurrentCallers()).isEqualTo(5000);
        assertThat(config.awaitEcho()).isTrue();
    }

    @Test
    @DisplayName("Resolves custom profile inheriting from base-profile")
    void resolvesCustomProfile() {
        stubCommonProperties("custom", "false");
        when(configSource.findRawValue("voicepulse.load.base-profile"))
                .thenReturn(Optional.of("smoke"));
        stubProfileProperties("smoke", "200", "10", "5", "99.0", "10", "150", "300", "1000");

        LoadTestConfig config = loadPlanService.buildLoadPlan();

        assertThat(config.preset()).isEqualTo(new LoadProfilePreset.Custom("smoke"));
    }

    @Test
    @DisplayName("Resolves soak profile with 100 callers, 30s ramp, and 600s default duration")
    void resolvesSoakProfile() {
        stubCommonProperties("soak", "false");
        stubProfileProperties("soak", "100", "30", "600", "99.5", "50", "150", "300", "1500");

        LoadTestConfig defaultSoak = loadPlanService.buildLoadPlan();

        assertThat(defaultSoak.preset()).isInstanceOf(LoadProfilePreset.Soak.class);
        assertThat(defaultSoak.preset().profileKey()).isEqualTo("soak");
        assertThat(defaultSoak.concurrentCallers()).isEqualTo(100);
        assertThat(defaultSoak.rampDuration()).isEqualTo(Duration.ofSeconds(30));
        assertThat(defaultSoak.callDuration()).isEqualTo(Duration.ofSeconds(600));
        assertThat(defaultSoak.sloBudget().maxResponseTimeMs()).isEqualTo(1500);
    }

    @Test
    @DisplayName("Resolves soak profile with 900s call duration override")
    void resolvesSoakProfileWith900sOverride() {
        stubCommonProperties("soak", "false");
        stubProfileProperties("soak", "100", "30", null, "99.5", "50", "150", "300", "1500");
        when(configSource.findRawValue(anyString())).thenReturn(Optional.empty());
        when(configSource.findRawValue("voicepulse.load.call-duration-seconds"))
                .thenReturn(Optional.of("900"));
        when(configSource.requireRawValue("voicepulse.load.call-duration-seconds"))
                .thenReturn("900");

        LoadTestConfig extendedSoak = loadPlanService.buildLoadPlan();

        assertThat(extendedSoak.preset()).isInstanceOf(LoadProfilePreset.Soak.class);
        assertThat(extendedSoak.callDuration()).isEqualTo(Duration.ofSeconds(900));
    }

    @Test
    @DisplayName("Fails fast with IllegalArgumentException on malformed numeric or boolean values")
    void failsFastOnMalformedProperties() {
        when(configSource.requireRawValue("voicepulse.load.profile")).thenReturn("smoke");
        when(configSource.requireRawValue("voicepulse.load.gateway.host")).thenReturn("localhost");
        when(configSource.requireRawValue("voicepulse.load.gateway.port")).thenReturn("not-a-port");

        assertThatThrownBy(() -> loadPlanService.buildLoadPlan())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("voicepulse.load.gateway.port");
    }

    @Test
    @DisplayName("Fails fast on malformed boolean property")
    void failsFastOnMalformedBoolean() {
        when(configSource.requireRawValue("voicepulse.load.profile")).thenReturn("smoke");
        when(configSource.requireRawValue("voicepulse.load.gateway.host")).thenReturn("localhost");
        when(configSource.requireRawValue("voicepulse.load.gateway.port")).thenReturn("8080");
        when(configSource.requireRawValue("voicepulse.load.gateway.tls")).thenReturn("maybe");

        assertThatThrownBy(() -> loadPlanService.buildLoadPlan())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("voicepulse.load.gateway.tls");
    }

    private void stubCommonProperties(String profile, String awaitEcho) {
        when(configSource.requireRawValue("voicepulse.load.profile")).thenReturn(profile);
        when(configSource.requireRawValue("voicepulse.load.gateway.host")).thenReturn("localhost");
        when(configSource.requireRawValue("voicepulse.load.gateway.port")).thenReturn("8080");
        when(configSource.requireRawValue("voicepulse.load.gateway.tls")).thenReturn("false");
        when(configSource.requireRawValue("voicepulse.load.frame-interval-ms")).thenReturn("20");
        when(configSource.requireRawValue("voicepulse.load.await-echo")).thenReturn(awaitEcho);
        when(configSource.requireRawValue("voicepulse.load.echo-timeout-ms")).thenReturn("2000");
        when(configSource.requireRawValue("voicepulse.load.audio.speech-burst-frames"))
                .thenReturn("50");
        when(configSource.requireRawValue("voicepulse.load.audio.silence-pause-frames"))
                .thenReturn("30");
    }

    private void stubProfileProperties(
            String profileKey,
            String callers,
            String rampSeconds,
            String callDurationSeconds,
            String minSuccessRate,
            String maxFailed,
            String p95Ms,
            String p99Ms,
            String maxMs) {
        String prefix = "voicepulse.load.profile." + profileKey + ".";
        if (callers != null) {
            when(configSource.requireRawValue(prefix + "concurrent-callers")).thenReturn(callers);
        }
        when(configSource.requireRawValue(prefix + "ramp-seconds")).thenReturn(rampSeconds);
        if (callDurationSeconds != null) {
            when(configSource.requireRawValue(prefix + "call-duration-seconds"))
                    .thenReturn(callDurationSeconds);
        }
        when(configSource.requireRawValue(prefix + "slo.min-success-rate-percent"))
                .thenReturn(minSuccessRate);
        when(configSource.requireRawValue(prefix + "slo.max-failed-requests"))
                .thenReturn(maxFailed);
        when(configSource.requireRawValue(prefix + "slo.p95-response-time-ms")).thenReturn(p95Ms);
        when(configSource.requireRawValue(prefix + "slo.p99-response-time-ms")).thenReturn(p99Ms);
        when(configSource.requireRawValue(prefix + "slo.max-response-time-ms")).thenReturn(maxMs);
    }
}
