package com.voicepulse.gateway.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.voicepulse.gateway.domain.model.CallSession;
import com.voicepulse.gateway.infrastructure.echo.EchoLatencyTracker;
import com.voicepulse.gateway.infrastructure.kafka.KafkaPublisherMetricsTracker;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.shared.model.CallSessionId;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.instancio.Instancio;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

@ExtendWith(MockitoExtension.class)
@DisplayName("GatewayMetricsBinder Unit Tests")
class GatewayMetricsBinderTest {

    @Mock private ObjectProvider<KafkaPublisherMetricsTracker> kafkaProvider;

    private ConcurrentSessionRegistry sessionRegistry;
    private EchoLatencyTracker echoLatencyTracker;
    private KafkaPublisherMetricsTracker kafkaTracker;
    private SimpleMeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        sessionRegistry = new ConcurrentSessionRegistry();
        echoLatencyTracker = new EchoLatencyTracker();
        kafkaTracker = new KafkaPublisherMetricsTracker();
        meterRegistry = new SimpleMeterRegistry();
    }

    @Test
    @DisplayName("Binds session, echo, and Kafka publisher meters backed by existing trackers")
    void bindTo_registersAndUpdatesAllMeters() {
        when(kafkaProvider.getIfAvailable()).thenReturn(kafkaTracker);
        GatewayMetricsBinder binder =
                new GatewayMetricsBinder(
                        sessionRegistry,
                        echoLatencyTracker,
                        kafkaProvider,
                        new GatewayObservabilityProperties("gw-test-01"));

        binder.bindTo(meterRegistry);

        CallSession session = Instancio.create(CallSession.class);
        sessionRegistry.save(session);

        CallSessionId echoSessionId = Instancio.create(CallSessionId.class);
        echoLatencyTracker.record(echoSessionId, 0L, 1_500L);

        kafkaTracker.recordAttempt();
        kafkaTracker.recordSuccess(800L);

        Gauge activeCalls =
                meterRegistry
                        .find("voicepulse_active_calls")
                        .tag("gateway_id", "gw-test-01")
                        .gauge();
        assertThat(activeCalls).isNotNull();
        assertThat(activeCalls.value()).isEqualTo(1.0);

        Gauge echoSessions = meterRegistry.find("voicepulse_echo_active_sessions").gauge();
        assertThat(echoSessions).isNotNull();
        assertThat(echoSessions.value()).isEqualTo(1.0);

        FunctionCounter echoFrames =
                meterRegistry.find("voicepulse_echo_frames_total").functionCounter();
        assertThat(echoFrames).isNotNull();
        assertThat(echoFrames.count()).isEqualTo(1.0);

        Timer echoRtt = meterRegistry.find("voicepulse_echo_rtt_seconds").timer();
        assertThat(echoRtt).isNotNull();
        assertThat(echoRtt.count()).isEqualTo(1L);

        FunctionCounter kafkaAttempts =
                meterRegistry
                        .find("voicepulse_audio_publish_attempts_total")
                        .tag("outcome", "attempt")
                        .functionCounter();
        assertThat(kafkaAttempts).isNotNull();
        assertThat(kafkaAttempts.count()).isEqualTo(1.0);

        Timer kafkaPublishSuccess =
                meterRegistry
                        .find("voicepulse_audio_publish_seconds")
                        .tag("outcome", "success")
                        .timer();
        assertThat(kafkaPublishSuccess).isNotNull();
        assertThat(kafkaPublishSuccess.count()).isEqualTo(1L);
    }
}
