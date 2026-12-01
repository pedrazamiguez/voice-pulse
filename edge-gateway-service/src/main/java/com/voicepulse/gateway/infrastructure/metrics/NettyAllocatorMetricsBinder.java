package com.voicepulse.gateway.infrastructure.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.buffer.PooledByteBufAllocatorMetric;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Micrometer {@link MeterBinder} exposing {@link PooledByteBufAllocator} direct/heap memory usage
 * and arena counts for Prometheus monitoring under high WebSocket concurrency.
 */
@Component
@RequiredArgsConstructor
public class NettyAllocatorMetricsBinder implements MeterBinder {

    private final @NonNull PooledByteBufAllocator allocator;
    private final @NonNull GatewayObservabilityProperties properties;

    @Override
    public void bindTo(MeterRegistry registry) {
        PooledByteBufAllocatorMetric metric = allocator.metric();
        String gatewayId = properties.gatewayId();

        Gauge.builder(
                        "voicepulse_netty_used_direct_memory_bytes",
                        metric,
                        PooledByteBufAllocatorMetric::usedDirectMemory)
                .description("Netty PooledByteBufAllocator currently used direct memory in bytes")
                .tag("gateway_id", gatewayId)
                .register(registry);

        Gauge.builder(
                        "voicepulse_netty_used_heap_memory_bytes",
                        metric,
                        PooledByteBufAllocatorMetric::usedHeapMemory)
                .description("Netty PooledByteBufAllocator currently used heap memory in bytes")
                .tag("gateway_id", gatewayId)
                .register(registry);

        Gauge.builder(
                        "voicepulse_netty_direct_arenas",
                        metric,
                        PooledByteBufAllocatorMetric::numDirectArenas)
                .description("Number of Netty direct memory arenas")
                .tag("gateway_id", gatewayId)
                .register(registry);

        Gauge.builder(
                        "voicepulse_netty_heap_arenas",
                        metric,
                        PooledByteBufAllocatorMetric::numHeapArenas)
                .description("Number of Netty heap memory arenas")
                .tag("gateway_id", gatewayId)
                .register(registry);

        Gauge.builder(
                        "voicepulse_netty_chunk_size_bytes",
                        metric,
                        PooledByteBufAllocatorMetric::chunkSize)
                .description("Netty PooledByteBufAllocator arena chunk size in bytes")
                .tag("gateway_id", gatewayId)
                .register(registry);
    }
}
