package com.voicepulse.gateway.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.netty.buffer.PooledByteBufAllocator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("NettyAllocatorMetricsBinder Unit Tests")
class NettyAllocatorMetricsBinderTest {

    @Test
    @DisplayName("Registers Netty PooledByteBufAllocator gauges with gateway_id tag")
    void registersNettyAllocatorGauges() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        GatewayObservabilityProperties obsProps = new GatewayObservabilityProperties("gw-test");
        NettyAllocatorMetricsBinder binder =
                new NettyAllocatorMetricsBinder(PooledByteBufAllocator.DEFAULT, obsProps);

        binder.bindTo(registry);

        assertThat(
                        registry.find("voicepulse_netty_used_direct_memory_bytes")
                                .tag("gateway_id", "gw-test")
                                .gauge())
                .isNotNull();
        assertThat(
                        registry.find("voicepulse_netty_used_heap_memory_bytes")
                                .tag("gateway_id", "gw-test")
                                .gauge())
                .isNotNull();
        assertThat(
                        registry.find("voicepulse_netty_direct_arenas")
                                .tag("gateway_id", "gw-test")
                                .gauge())
                .isNotNull();
        assertThat(
                        registry.find("voicepulse_netty_heap_arenas")
                                .tag("gateway_id", "gw-test")
                                .gauge())
                .isNotNull();
        assertThat(
                        registry.find("voicepulse_netty_chunk_size_bytes")
                                .tag("gateway_id", "gw-test")
                                .gauge())
                .isNotNull();
    }
}
