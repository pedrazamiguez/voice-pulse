package com.voicepulse.routing.infrastructure.metrics;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.listener.RecordInterceptor;

/**
 * Spring Kafka {@link RecordInterceptor} measuring ticket intent handoff processing latency into
 * {@code voicepulse_handoff_dispatch_seconds}.
 */
public class MeteringTicketIntentRecordInterceptor implements RecordInterceptor<String, Object> {

    private static final String METRIC_HANDOFF_DISPATCH = "voicepulse_handoff_dispatch_seconds";

    private final Timer dispatchTimer;
    private final ThreadLocal<Long> startNanos = new ThreadLocal<>();

    /**
     * Creates a Kafka record interceptor recording ticket handoff dispatch latency.
     *
     * @param meterRegistry Micrometer registry
     */
    public MeteringTicketIntentRecordInterceptor(MeterRegistry meterRegistry) {
        Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
        this.dispatchTimer =
                Timer.builder(METRIC_HANDOFF_DISPATCH)
                        .description("Time from ticket intent consumption to handoff completion")
                        .tag("stage", "kafka_consume")
                        .register(meterRegistry);
    }

    @Override
    public ConsumerRecord<String, Object> intercept(
            ConsumerRecord<String, Object> record, Consumer<String, Object> consumer) {
        startNanos.set(System.nanoTime());
        return record;
    }

    @Override
    public void afterRecord(
            ConsumerRecord<String, Object> record, Consumer<String, Object> consumer) {
        Long started = startNanos.get();
        if (started != null) {
            try {
                dispatchTimer.record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
            } finally {
                startNanos.remove();
            }
        }
    }
}
