package com.voicepulse.conversation.infrastructure.kafka.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.voicepulse.conversation.domain.ports.outbound.CallControlDispatcherPort;
import com.voicepulse.conversation.infrastructure.kafka.config.WorkerBackpressureProperties;
import com.voicepulse.shared.event.BackpressureSignal;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.model.CallId;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("WorkerBackpressureMonitor Hysteresis Unit Tests")
class WorkerBackpressureMonitorTest {

    @Mock private CallControlDispatcherPort dispatcher;
    @Captor private ArgumentCaptor<CallControlEnvelope> envelopeCaptor;

    @Test
    @DisplayName("Emits BackpressureSignal only on high/low watermark hysteresis transitions")
    void emitsSignalsOnWatermarkTransitions() {
        WorkerBackpressureProperties props =
                new WorkerBackpressureProperties(100, Duration.ofMillis(25), 80, 40);
        WorkerBackpressureMonitor monitor = new WorkerBackpressureMonitor(dispatcher, props, 4);
        CallId callId = CallId.generate();

        // Below high watermark -> no signal
        monitor.evaluateAndSignal(callId, 1, 75, 100);
        assertThat(monitor.activeBackpressureStripeCount()).isZero();

        // Crosses high watermark (>= 80%) -> pauseRequested=true
        monitor.evaluateAndSignal(callId, 1, 85, 100);
        assertThat(monitor.activeBackpressureStripeCount()).isEqualTo(1);
        assertThat(monitor.isStripeBackpressureActive(1)).isTrue();

        // Still above low watermark (50% > 40%) -> hysteresis holds, no duplicate signal
        monitor.evaluateAndSignal(callId, 1, 50, 100);
        assertThat(monitor.activeBackpressureStripeCount()).isEqualTo(1);

        // Drops to <= low watermark (35% <= 40%) -> pauseRequested=false
        monitor.evaluateAndSignal(callId, 1, 35, 100);
        assertThat(monitor.activeBackpressureStripeCount()).isZero();
        assertThat(monitor.isStripeBackpressureActive(1)).isFalse();

        verify(dispatcher, times(2)).dispatch(envelopeCaptor.capture());
        verifyNoMoreInteractions(dispatcher);

        BackpressureSignal pause = (BackpressureSignal) envelopeCaptor.getAllValues().get(0);
        BackpressureSignal resume = (BackpressureSignal) envelopeCaptor.getAllValues().get(1);
        assertThat(pause.pauseRequested()).isTrue();
        assertThat(pause.bufferFillRatioPercent()).isEqualTo(85);
        assertThat(resume.pauseRequested()).isFalse();
        assertThat(resume.bufferFillRatioPercent()).isEqualTo(35);
    }
}
