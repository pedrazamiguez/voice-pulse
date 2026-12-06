package com.voicepulse.loadgen.domain.service;

import com.voicepulse.loadgen.domain.model.AudioFrameSchedule;
import com.voicepulse.loadgen.domain.model.LoadProfilePreset;
import com.voicepulse.loadgen.domain.model.LoadTestConfig;
import com.voicepulse.loadgen.domain.model.SloBudget;
import com.voicepulse.loadgen.domain.ports.inbound.BuildLoadPlanUseCase;
import com.voicepulse.loadgen.domain.ports.outbound.LoadConfigSourcePort;
import java.time.Duration;
import java.util.Objects;

/**
 * Pure domain service resolving active load-test profiles and runtime overrides into a validated
 * {@link LoadTestConfig}.
 */
public final class LoadPlanService implements BuildLoadPlanUseCase {

    private final LoadConfigSourcePort configSource;

    public LoadPlanService(LoadConfigSourcePort configSource) {
        this.configSource = Objects.requireNonNull(configSource, "configSource must not be null");
    }

    @Override
    public LoadTestConfig buildLoadPlan() {
        String rawProfile = configSource.requireRawValue("voicepulse.load.profile").trim();
        LoadProfilePreset preset = resolvePreset(rawProfile);
        String profilePrefix = "voicepulse.load.profile." + preset.profileKey() + ".";

        String gatewayHost = configSource.requireRawValue("voicepulse.load.gateway.host").trim();
        int gatewayPort = parseInt("voicepulse.load.gateway.port");
        boolean tlsEnabled = parseBoolean("voicepulse.load.gateway.tls");

        int concurrentCallers =
                resolveProfileInt(
                        "voicepulse.load.concurrent-callers", profilePrefix + "concurrent-callers");
        Duration rampDuration =
                Duration.ofSeconds(
                        resolveProfileLong(
                                "voicepulse.load.ramp-seconds", profilePrefix + "ramp-seconds"));
        Duration callDuration =
                Duration.ofSeconds(
                        resolveProfileLong(
                                "voicepulse.load.call-duration-seconds",
                                profilePrefix + "call-duration-seconds"));
        int frameIntervalMs = parseInt("voicepulse.load.frame-interval-ms");
        boolean awaitEcho = parseBoolean("voicepulse.load.await-echo");
        Duration echoTimeout = Duration.ofMillis(parseLong("voicepulse.load.echo-timeout-ms"));

        AudioFrameSchedule audioSchedule =
                new AudioFrameSchedule(
                        parseInt("voicepulse.load.audio.speech-burst-frames"),
                        parseInt("voicepulse.load.audio.silence-pause-frames"));

        SloBudget sloBudget =
                new SloBudget(
                        resolveProfileDouble(
                                "voicepulse.load.slo.min-success-rate-percent",
                                profilePrefix + "slo.min-success-rate-percent"),
                        resolveProfileLong(
                                "voicepulse.load.slo.max-failed-requests",
                                profilePrefix + "slo.max-failed-requests"),
                        resolveProfileInt(
                                "voicepulse.load.slo.p95-response-time-ms",
                                profilePrefix + "slo.p95-response-time-ms"),
                        resolveProfileInt(
                                "voicepulse.load.slo.p99-response-time-ms",
                                profilePrefix + "slo.p99-response-time-ms"),
                        resolveProfileInt(
                                "voicepulse.load.slo.max-response-time-ms",
                                profilePrefix + "slo.max-response-time-ms"));

        return new LoadTestConfig(
                preset,
                gatewayHost,
                gatewayPort,
                tlsEnabled,
                concurrentCallers,
                rampDuration,
                callDuration,
                frameIntervalMs,
                awaitEcho,
                echoTimeout,
                audioSchedule,
                sloBudget);
    }

    private LoadProfilePreset resolvePreset(String rawProfile) {
        return switch (rawProfile) {
            case "smoke" -> new LoadProfilePreset.Smoke();
            case "soak" -> new LoadProfilePreset.Soak();
            case "storm_surge" -> new LoadProfilePreset.StormSurge();
            case "custom" ->
                    new LoadProfilePreset.Custom(
                            configSource
                                    .findRawValue("voicepulse.load.base-profile")
                                    .orElse("smoke")
                                    .trim());
            default -> new LoadProfilePreset.Custom(rawProfile);
        };
    }

    private int resolveProfileInt(String overrideKey, String profileKey) {
        String key = configSource.findRawValue(overrideKey).isPresent() ? overrideKey : profileKey;
        return parseInt(key);
    }

    private long resolveProfileLong(String overrideKey, String profileKey) {
        String key = configSource.findRawValue(overrideKey).isPresent() ? overrideKey : profileKey;
        return parseLong(key);
    }

    private double resolveProfileDouble(String overrideKey, String profileKey) {
        String key = configSource.findRawValue(overrideKey).isPresent() ? overrideKey : profileKey;
        return parseDouble(key);
    }

    private int parseInt(String key) {
        String raw = configSource.requireRawValue(key).trim();
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(
                    "Invalid integer for property '" + key + "': " + raw, ex);
        }
    }

    private long parseLong(String key) {
        String raw = configSource.requireRawValue(key).trim();
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(
                    "Invalid long for property '" + key + "': " + raw, ex);
        }
    }

    private double parseDouble(String key) {
        String raw = configSource.requireRawValue(key).trim();
        try {
            return Double.parseDouble(raw);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(
                    "Invalid double for property '" + key + "': " + raw, ex);
        }
    }

    private boolean parseBoolean(String key) {
        String raw = configSource.requireRawValue(key).trim();
        if ("true".equalsIgnoreCase(raw)) {
            return true;
        }
        if ("false".equalsIgnoreCase(raw)) {
            return false;
        }
        throw new IllegalArgumentException("Invalid boolean for property '" + key + "': " + raw);
    }
}
