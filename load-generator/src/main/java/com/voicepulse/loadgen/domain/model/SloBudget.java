package com.voicepulse.loadgen.domain.model;

/**
 * Immutable Service-Level Objective (SLO) thresholds enforced by Gatling global assertions.
 *
 * @param minSuccessRatePercent minimum required request success percentage in {@code (0, 100]}
 * @param maxFailedRequests maximum allowed failed requests ({@code >= 0})
 * @param p95ResponseTimeMs maximum allowed 95th-percentile latency in milliseconds
 * @param p99ResponseTimeMs maximum allowed 99th-percentile latency in milliseconds
 * @param maxResponseTimeMs maximum allowed worst-case latency in milliseconds
 */
public record SloBudget(
        double minSuccessRatePercent,
        long maxFailedRequests,
        int p95ResponseTimeMs,
        int p99ResponseTimeMs,
        int maxResponseTimeMs) {

    public SloBudget {
        if (Double.isNaN(minSuccessRatePercent)
                || minSuccessRatePercent <= 0.0
                || minSuccessRatePercent > 100.0) {
            throw new IllegalArgumentException(
                    "minSuccessRatePercent must be in (0, 100]: " + minSuccessRatePercent);
        }
        if (maxFailedRequests < 0L) {
            throw new IllegalArgumentException(
                    "maxFailedRequests must be >= 0: " + maxFailedRequests);
        }
        if (p95ResponseTimeMs <= 0) {
            throw new IllegalArgumentException(
                    "p95ResponseTimeMs must be positive: " + p95ResponseTimeMs);
        }
        if (p99ResponseTimeMs < p95ResponseTimeMs) {
            throw new IllegalArgumentException(
                    "p99ResponseTimeMs ("
                            + p99ResponseTimeMs
                            + ") must be >= p95ResponseTimeMs ("
                            + p95ResponseTimeMs
                            + ")");
        }
        if (maxResponseTimeMs < p99ResponseTimeMs) {
            throw new IllegalArgumentException(
                    "maxResponseTimeMs ("
                            + maxResponseTimeMs
                            + ") must be >= p99ResponseTimeMs ("
                            + p99ResponseTimeMs
                            + ")");
        }
    }
}
