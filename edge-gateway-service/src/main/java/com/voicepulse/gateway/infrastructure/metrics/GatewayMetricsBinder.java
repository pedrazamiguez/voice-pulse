package com.voicepulse.gateway.infrastructure.metrics;

import com.voicepulse.gateway.infrastructure.echo.EchoLatencyTracker;
import com.voicepulse.gateway.infrastructure.kafka.KafkaPublisherMetricsTracker;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Micrometer {@link MeterBinder} reconciling gateway session registry, echo latency tracker, and
 * Kafka publisher tracker state into Prometheus-compatible gauges, function counters, and timers.
 */
@Component
@RequiredArgsConstructor
public class GatewayMetricsBinder implements MeterBinder {

    private final @NonNull ConcurrentSessionRegistry sessionRegistry;
    private final @NonNull EchoLatencyTracker echoLatencyTracker;
    private final @NonNull ObjectProvider<KafkaPublisherMetricsTracker> kafkaTrackerProvider;
    private final @NonNull GatewayObservabilityProperties properties;

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder(
                        "voicepulse_active_calls",
                        sessionRegistry,
                        ConcurrentSessionRegistry::activeSessionCount)
                .description("Current concurrent open WebSocket call sessions")
                .tag("gateway_id", properties.gatewayId())
                .register(registry);

        Gauge.builder(
                        "voicepulse_echo_active_sessions",
                        echoLatencyTracker,
                        EchoLatencyTracker::activeSessionCount)
                .description("Current active loopback echo sessions")
                .register(registry);

        FunctionCounter.builder(
                        "voicepulse_echo_frames_total",
                        echoLatencyTracker,
                        EchoLatencyTracker::totalEchoedFrames)
                .description("Total loopback audio frames echoed")
                .register(registry);

        echoLatencyTracker.attachMeterRegistry(registry);

        KafkaPublisherMetricsTracker kafkaTracker = kafkaTrackerProvider.getIfAvailable();
        if (kafkaTracker != null) {
            FunctionCounter.builder(
                            "voicepulse_audio_publish_attempts_total",
                            kafkaTracker,
                            KafkaPublisherMetricsTracker::totalAttempts)
                    .description("Total Kafka audio frame publish attempts")
                    .tag("outcome", "attempt")
                    .register(registry);

            FunctionCounter.builder(
                            "voicepulse_audio_publish_attempts_total",
                            kafkaTracker,
                            KafkaPublisherMetricsTracker::successfulFrames)
                    .description("Total Kafka audio frame publish attempts")
                    .tag("outcome", "success")
                    .register(registry);

            FunctionCounter.builder(
                            "voicepulse_audio_publish_attempts_total",
                            kafkaTracker,
                            KafkaPublisherMetricsTracker::failedFrames)
                    .description("Total Kafka audio frame publish attempts")
                    .tag("outcome", "failure")
                    .register(registry);

            kafkaTracker.attachMeterRegistry(registry);
        }
    }
}
