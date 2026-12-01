package com.voicepulse.conversation.infrastructure.kafka.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast configuration properties for {@link
 * com.voicepulse.conversation.infrastructure.kafka.worker.PinnedAudioWorkerPool} bounded queue
 * capacity and backpressure watermark hysteresis.
 */
@ConfigurationProperties(prefix = "voicepulse.conversation.worker.backpressure")
public record WorkerBackpressureProperties(
        int queueCapacity,
        Duration offerTimeout,
        int highWatermarkPercent,
        int lowWatermarkPercent) {

    public WorkerBackpressureProperties {
        if (queueCapacity <= 0) {
            throw new IllegalArgumentException("queueCapacity must be positive: " + queueCapacity);
        }
        if (offerTimeout == null || offerTimeout.isNegative()) {
            throw new IllegalArgumentException(
                    "offerTimeout must be non-negative: " + offerTimeout);
        }
        if (lowWatermarkPercent <= 0 || lowWatermarkPercent >= 100) {
            throw new IllegalArgumentException(
                    "lowWatermarkPercent must be in (0, 100): " + lowWatermarkPercent);
        }
        if (highWatermarkPercent <= lowWatermarkPercent || highWatermarkPercent > 100) {
            throw new IllegalArgumentException(
                    "highWatermarkPercent ("
                            + highWatermarkPercent
                            + ") must be > lowWatermarkPercent ("
                            + lowWatermarkPercent
                            + ") and <= 100");
        }
    }
}
