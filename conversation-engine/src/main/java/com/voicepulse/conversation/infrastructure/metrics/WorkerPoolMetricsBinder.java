package com.voicepulse.conversation.infrastructure.metrics;

import com.voicepulse.conversation.infrastructure.kafka.worker.PinnedAudioWorkerPool;
import com.voicepulse.conversation.infrastructure.kafka.worker.WorkerBackpressureMonitor;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Micrometer {@link MeterBinder} exposing {@link PinnedAudioWorkerPool} bounded queue depth,
 * saturation/rejection counters, and active backpressure stripe gauges.
 */
@Component
public class WorkerPoolMetricsBinder implements MeterBinder {

    private final ObjectProvider<PinnedAudioWorkerPool> workerPoolProvider;
    private final ObjectProvider<WorkerBackpressureMonitor> backpressureMonitorProvider;

    public WorkerPoolMetricsBinder(
            ObjectProvider<PinnedAudioWorkerPool> workerPoolProvider,
            ObjectProvider<WorkerBackpressureMonitor> backpressureMonitorProvider) {
        this.workerPoolProvider = workerPoolProvider;
        this.backpressureMonitorProvider = backpressureMonitorProvider;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        PinnedAudioWorkerPool pool = workerPoolProvider.getIfAvailable();
        if (pool != null) {
            Gauge.builder(
                            "voicepulse_worker_pool_queue_depth",
                            pool,
                            PinnedAudioWorkerPool::totalQueuedTasks)
                    .description("Total queued tasks across all PinnedAudioWorkerPool stripes")
                    .register(registry);

            FunctionCounter.builder(
                            "voicepulse_worker_pool_saturation_events_total",
                            pool,
                            PinnedAudioWorkerPool::saturationEvents)
                    .description("Total PinnedAudioWorkerPool bounded queue saturation events")
                    .register(registry);

            FunctionCounter.builder(
                            "voicepulse_worker_pool_rejected_tasks_total",
                            pool,
                            PinnedAudioWorkerPool::rejectedTasks)
                    .description("Total PinnedAudioWorkerPool tasks shed after offer timeout")
                    .register(registry);
        }

        WorkerBackpressureMonitor monitor = backpressureMonitorProvider.getIfAvailable();
        if (monitor != null) {
            Gauge.builder(
                            "voicepulse_worker_pool_backpressure_active",
                            monitor,
                            WorkerBackpressureMonitor::activeBackpressureStripeCount)
                    .description("Number of PinnedAudioWorkerPool stripes with active backpressure")
                    .register(registry);
        }
    }
}
