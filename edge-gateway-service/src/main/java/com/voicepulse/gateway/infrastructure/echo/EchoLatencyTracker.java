package com.voicepulse.gateway.infrastructure.echo;

import com.voicepulse.shared.model.CallSessionId;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/**
 * Thread-safe telemetry tracker accumulating real-time latency and frame sequencing metrics across
 * active loopback audio call sessions.
 */
@Component
public class EchoLatencyTracker {

    private final ConcurrentHashMap<CallSessionId, EchoSessionTelemetry> sessionTrackers =
            new ConcurrentHashMap<>();
    private final AtomicLong cumulativeFrames = new AtomicLong(0L);
    private final AtomicReference<Timer> rttTimer = new AtomicReference<>();

    /**
     * Attaches a Micrometer {@link MeterRegistry} to record loopback echo round-trip latency.
     *
     * @param meterRegistry Micrometer registry
     */
    public void attachMeterRegistry(MeterRegistry meterRegistry) {
        Objects.requireNonNull(meterRegistry, "meterRegistry cannot be null");
        rttTimer.set(
                Timer.builder("voicepulse_echo_rtt_seconds")
                        .description("Round-trip latency distribution for loopback audio echo")
                        .register(meterRegistry));
    }

    /**
     * Records a newly echoed audio frame for the given call session.
     *
     * @param sessionId the call session identifier
     * @param sequenceNumber sequence number of the echoed frame
     * @param rttMicros observed round-trip latency in microseconds
     */
    public void record(CallSessionId sessionId, long sequenceNumber, long rttMicros) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        sessionTrackers
                .computeIfAbsent(sessionId, id -> new EchoSessionTelemetry())
                .record(sequenceNumber, rttMicros);
        cumulativeFrames.incrementAndGet();
        Timer timer = rttTimer.get();
        if (timer != null) {
            timer.record(Math.max(0L, rttMicros), TimeUnit.MICROSECONDS);
        }
    }

    /**
     * Returns a point-in-time snapshot of latency metrics for a specific call session.
     *
     * @param sessionId the call session identifier
     * @return current latency metrics, or {@link EchoLatencyMetrics#empty()} if unobserved
     */
    public EchoLatencyMetrics getMetrics(CallSessionId sessionId) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        EchoSessionTelemetry tracker = sessionTrackers.get(sessionId);
        if (tracker == null) {
            return EchoLatencyMetrics.empty();
        }
        return tracker.snapshot();
    }

    /**
     * Returns the current number of active echo sessions tracked.
     *
     * @return active echo session count
     */
    public int activeSessionCount() {
        return sessionTrackers.size();
    }

    /**
     * Returns the cumulative count of echoed frames across all sessions.
     *
     * @return cumulative echoed frame count
     */
    public long totalEchoedFrames() {
        return cumulativeFrames.get();
    }

    /**
     * Purges recorded telemetry metrics for a terminated call session.
     *
     * @param sessionId the call session identifier
     */
    public void reset(CallSessionId sessionId) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        sessionTrackers.remove(sessionId);
    }

    /** Clears all session telemetry across all tracked call sessions. */
    public void clear() {
        sessionTrackers.clear();
        cumulativeFrames.set(0L);
    }
}
