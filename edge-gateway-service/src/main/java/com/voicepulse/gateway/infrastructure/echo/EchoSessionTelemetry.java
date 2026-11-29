package com.voicepulse.gateway.infrastructure.echo;

import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;

/** Thread-safe telemetry accumulator for per-session loopback echo latency metrics. */
@Slf4j
final class EchoSessionTelemetry {

    private final AtomicLong totalFrames = new AtomicLong(0L);
    private final AtomicLong totalMicros = new AtomicLong(0L);
    private final AtomicLong lastMicros = new AtomicLong(0L);
    private final AtomicLong minMicros = new AtomicLong(Long.MAX_VALUE);
    private final AtomicLong maxMicros = new AtomicLong(0L);
    private final AtomicLong lastSeq = new AtomicLong(-1L);
    private final AtomicLong discontinuities = new AtomicLong(0L);

    void record(long sequenceNumber, long rttMicros) {
        long prevSeq = lastSeq.getAndSet(sequenceNumber);
        if (prevSeq >= 0 && sequenceNumber != prevSeq + 1) {
            discontinuities.incrementAndGet();
            log.warn(
                    "Sequence discontinuity detected: expected seq={}, received seq={}",
                    prevSeq + 1,
                    sequenceNumber);
        }

        totalFrames.incrementAndGet();
        totalMicros.addAndGet(rttMicros);
        lastMicros.set(rttMicros);

        minMicros.accumulateAndGet(rttMicros, Math::min);
        maxMicros.accumulateAndGet(rttMicros, Math::max);
    }

    long totalFrames() {
        return totalFrames.get();
    }

    long discontinuities() {
        return discontinuities.get();
    }

    EchoLatencyMetrics snapshot() {
        long frames = totalFrames.get();
        if (frames == 0) {
            return EchoLatencyMetrics.empty();
        }
        long last = lastMicros.get();
        long min = minMicros.get();
        long max = maxMicros.get();
        double avgMs = (totalMicros.get() / (double) frames) / 1000.0;
        return new EchoLatencyMetrics(
                last,
                last / 1000.0,
                (min == Long.MAX_VALUE) ? 0L : min,
                max,
                avgMs,
                frames,
                discontinuities.get());
    }
}
