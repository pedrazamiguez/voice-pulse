package com.voicepulse.loadgen.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.instancio.Select.field;

import java.time.Duration;
import org.instancio.Instancio;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("LoadTestConfig & Value Objects Domain Tests")
class LoadTestConfigDomainTest {

    @Test
    @DisplayName("Computes derived framesPerCall, URLs, and callAudioPath cleanly")
    void computesDerivedPropertiesAndUrls() {
        SloBudget slo = new SloBudget(99.5, 50L, 150, 300, 1000);
        AudioFrameSchedule schedule = new AudioFrameSchedule(50, 30);
        LoadTestConfig config =
                Instancio.of(LoadTestConfig.class)
                        .set(field(LoadTestConfig::preset), new LoadProfilePreset.Smoke())
                        .set(field(LoadTestConfig::gatewayHost), "gateway.voicepulse.local")
                        .set(field(LoadTestConfig::gatewayPort), 8443)
                        .set(field(LoadTestConfig::tlsEnabled), true)
                        .set(field(LoadTestConfig::concurrentCallers), 200)
                        .set(field(LoadTestConfig::rampDuration), Duration.ofSeconds(10))
                        .set(field(LoadTestConfig::callDuration), Duration.ofSeconds(5))
                        .set(field(LoadTestConfig::frameIntervalMs), 20)
                        .set(field(LoadTestConfig::awaitEcho), false)
                        .set(field(LoadTestConfig::echoTimeout), Duration.ofSeconds(2))
                        .set(field(LoadTestConfig::audioSchedule), schedule)
                        .set(field(LoadTestConfig::sloBudget), slo)
                        .create();

        assertThat(config.framesPerCall()).isEqualTo(250);
        assertThat(config.httpBaseUrl()).isEqualTo("https://gateway.voicepulse.local:8443");
        assertThat(config.wsBaseUrl()).isEqualTo("wss://gateway.voicepulse.local:8443");
        assertThat(config.callAudioPath("abc-123")).isEqualTo("/ws/calls/abc-123/audio");
        assertThat(schedule.cycleLength()).isEqualTo(80);
    }

    @Test
    @DisplayName("Uses plain ws:// and http:// schemes when TLS is disabled")
    void usesPlainSchemesWhenTlsDisabled() {
        LoadTestConfig config = validConfig(false);

        assertThat(config.httpBaseUrl()).isEqualTo("http://localhost:8080");
        assertThat(config.wsBaseUrl()).isEqualTo("ws://localhost:8080");
    }

    @Test
    @DisplayName("Fails fast on blank host, invalid port, or non-positive durations")
    void failsFastOnInvalidConfigValues() {
        SloBudget slo = new SloBudget(99.0, 10L, 100, 200, 500);
        AudioFrameSchedule schedule = new AudioFrameSchedule(50, 30);
        LoadProfilePreset preset = new LoadProfilePreset.Smoke();

        assertThatThrownBy(
                        () ->
                                new LoadTestConfig(
                                        preset,
                                        "  ",
                                        8080,
                                        false,
                                        10,
                                        Duration.ofSeconds(1),
                                        Duration.ofSeconds(1),
                                        20,
                                        false,
                                        Duration.ofSeconds(1),
                                        schedule,
                                        slo))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(
                        () ->
                                new LoadTestConfig(
                                        preset,
                                        "localhost",
                                        0,
                                        false,
                                        10,
                                        Duration.ofSeconds(1),
                                        Duration.ofSeconds(1),
                                        20,
                                        false,
                                        Duration.ofSeconds(1),
                                        schedule,
                                        slo))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(
                        () ->
                                new LoadTestConfig(
                                        preset,
                                        "localhost",
                                        65536,
                                        false,
                                        10,
                                        Duration.ofSeconds(1),
                                        Duration.ofSeconds(1),
                                        20,
                                        false,
                                        Duration.ofSeconds(1),
                                        schedule,
                                        slo))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(
                        () ->
                                new LoadTestConfig(
                                        preset,
                                        "localhost",
                                        8080,
                                        false,
                                        0,
                                        Duration.ofSeconds(1),
                                        Duration.ofSeconds(1),
                                        20,
                                        false,
                                        Duration.ofSeconds(1),
                                        schedule,
                                        slo))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(
                        () ->
                                new LoadTestConfig(
                                        preset,
                                        "localhost",
                                        8080,
                                        false,
                                        10,
                                        Duration.ZERO,
                                        Duration.ofSeconds(1),
                                        20,
                                        false,
                                        Duration.ofSeconds(1),
                                        schedule,
                                        slo))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(
                        () ->
                                new LoadTestConfig(
                                        preset,
                                        "localhost",
                                        8080,
                                        false,
                                        10,
                                        Duration.ofSeconds(1),
                                        Duration.ofMillis(-5),
                                        20,
                                        false,
                                        Duration.ofSeconds(1),
                                        schedule,
                                        slo))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(
                        () ->
                                new LoadTestConfig(
                                        preset,
                                        "localhost",
                                        8080,
                                        false,
                                        10,
                                        Duration.ofSeconds(1),
                                        Duration.ofSeconds(1),
                                        0,
                                        false,
                                        Duration.ofSeconds(1),
                                        schedule,
                                        slo))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Validates SloBudget ordering, AudioFrameSchedule bounds, and Custom preset")
    void validatesSloBudgetAndScheduleAndCustomPreset() {
        assertThatThrownBy(() -> new SloBudget(0.0, 0L, 100, 200, 300))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SloBudget(101.0, 0L, 100, 200, 300))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SloBudget(99.0, -1L, 100, 200, 300))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SloBudget(99.0, 0L, 200, 100, 300))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SloBudget(99.0, 0L, 100, 300, 200))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new AudioFrameSchedule(0, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AudioFrameSchedule(10, -1))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new LoadProfilePreset.Custom("  "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new LoadProfilePreset.Custom("smoke").profileKey()).isEqualTo("smoke");
        assertThat(new LoadProfilePreset.Soak().profileKey()).isEqualTo("soak");
        assertThat(new LoadProfilePreset.StormSurge().profileKey()).isEqualTo("storm_surge");

        LoadTestConfig config = validConfig(false);
        assertThatThrownBy(() -> config.callAudioPath(" "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Computes framesPerCall for 600s and 900s soak durations at 20ms cadence")
    void computesFramesPerCallForSoakDurations() {
        LoadTestConfig soak600 =
                Instancio.of(LoadTestConfig.class)
                        .set(field(LoadTestConfig::preset), new LoadProfilePreset.Soak())
                        .set(field(LoadTestConfig::gatewayHost), "localhost")
                        .set(field(LoadTestConfig::gatewayPort), 8080)
                        .set(field(LoadTestConfig::concurrentCallers), 100)
                        .set(field(LoadTestConfig::rampDuration), Duration.ofSeconds(30))
                        .set(field(LoadTestConfig::callDuration), Duration.ofSeconds(600))
                        .set(field(LoadTestConfig::frameIntervalMs), 20)
                        .set(field(LoadTestConfig::echoTimeout), Duration.ofSeconds(2))
                        .set(field(LoadTestConfig::audioSchedule), new AudioFrameSchedule(50, 30))
                        .set(
                                field(LoadTestConfig::sloBudget),
                                new SloBudget(99.5, 50L, 150, 300, 1500))
                        .create();

        assertThat(soak600.framesPerCall()).isEqualTo(30_000);

        LoadTestConfig soak900 =
                Instancio.of(LoadTestConfig.class)
                        .set(field(LoadTestConfig::preset), new LoadProfilePreset.Soak())
                        .set(field(LoadTestConfig::gatewayHost), "localhost")
                        .set(field(LoadTestConfig::gatewayPort), 8080)
                        .set(field(LoadTestConfig::concurrentCallers), 100)
                        .set(field(LoadTestConfig::rampDuration), Duration.ofSeconds(30))
                        .set(field(LoadTestConfig::callDuration), Duration.ofSeconds(900))
                        .set(field(LoadTestConfig::frameIntervalMs), 20)
                        .set(field(LoadTestConfig::echoTimeout), Duration.ofSeconds(2))
                        .set(field(LoadTestConfig::audioSchedule), new AudioFrameSchedule(50, 30))
                        .set(
                                field(LoadTestConfig::sloBudget),
                                new SloBudget(99.5, 50L, 150, 300, 1500))
                        .create();

        assertThat(soak900.framesPerCall()).isEqualTo(45_000);
    }

    private LoadTestConfig validConfig(boolean tlsEnabled) {
        return new LoadTestConfig(
                new LoadProfilePreset.Smoke(),
                "localhost",
                8080,
                tlsEnabled,
                200,
                Duration.ofSeconds(10),
                Duration.ofSeconds(5),
                20,
                false,
                Duration.ofSeconds(2),
                new AudioFrameSchedule(50, 30),
                new SloBudget(99.0, 10L, 150, 300, 1000));
    }
}
