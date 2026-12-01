package com.voicepulse.loadgen.domain.model;

import java.time.Duration;
import java.util.Objects;

/** Validated, immutable execution configuration for a VoicePulse Gatling load simulation. */
public record LoadTestConfig(
        LoadProfilePreset preset,
        String gatewayHost,
        int gatewayPort,
        boolean tlsEnabled,
        int concurrentCallers,
        Duration rampDuration,
        Duration callDuration,
        int frameIntervalMs,
        boolean awaitEcho,
        Duration echoTimeout,
        AudioFrameSchedule audioSchedule,
        SloBudget sloBudget) {

    public LoadTestConfig {
        Objects.requireNonNull(preset, "preset must not be null");
        if (gatewayHost == null || gatewayHost.isBlank()) {
            throw new IllegalArgumentException("gatewayHost must not be blank");
        }
        if (gatewayPort < 1 || gatewayPort > 65535) {
            throw new IllegalArgumentException("gatewayPort must be in [1, 65535]: " + gatewayPort);
        }
        if (concurrentCallers <= 0) {
            throw new IllegalArgumentException(
                    "concurrentCallers must be positive: " + concurrentCallers);
        }
        Objects.requireNonNull(rampDuration, "rampDuration must not be null");
        if (rampDuration.isZero() || rampDuration.isNegative()) {
            throw new IllegalArgumentException("rampDuration must be positive: " + rampDuration);
        }
        Objects.requireNonNull(callDuration, "callDuration must not be null");
        if (callDuration.isZero() || callDuration.isNegative()) {
            throw new IllegalArgumentException("callDuration must be positive: " + callDuration);
        }
        if (frameIntervalMs <= 0) {
            throw new IllegalArgumentException(
                    "frameIntervalMs must be positive: " + frameIntervalMs);
        }
        Objects.requireNonNull(echoTimeout, "echoTimeout must not be null");
        if (echoTimeout.isZero() || echoTimeout.isNegative()) {
            throw new IllegalArgumentException("echoTimeout must be positive: " + echoTimeout);
        }
        Objects.requireNonNull(audioSchedule, "audioSchedule must not be null");
        Objects.requireNonNull(sloBudget, "sloBudget must not be null");
    }

    /** Returns the number of audio frames each virtual caller transmits during its call. */
    public int framesPerCall() {
        return (int) Math.max(1L, callDuration.toMillis() / frameIntervalMs);
    }

    /** Returns the HTTP/HTTPS base URL for Gatling protocol configuration. */
    public String httpBaseUrl() {
        String scheme = tlsEnabled ? "https://" : "http://";
        return scheme + gatewayHost + ":" + gatewayPort;
    }

    /** Returns the WS/WSS base URL for Gatling WebSocket connections. */
    public String wsBaseUrl() {
        String scheme = tlsEnabled ? "wss://" : "ws://";
        return scheme + gatewayHost + ":" + gatewayPort;
    }

    /** Formats the gateway WebSocket audio ingestion path for the given call identifier. */
    public String callAudioPath(String callId) {
        if (callId == null || callId.isBlank()) {
            throw new IllegalArgumentException("callId must not be blank");
        }
        return "/ws/calls/" + callId + "/audio";
    }
}
