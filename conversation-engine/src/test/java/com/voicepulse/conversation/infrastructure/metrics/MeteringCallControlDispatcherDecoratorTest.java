package com.voicepulse.conversation.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

import com.voicepulse.conversation.domain.ports.outbound.CallControlDispatcherPort;
import com.voicepulse.shared.event.BargeInInterrupt;
import com.voicepulse.shared.event.CallStarted;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.instancio.Instancio;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("MeteringCallControlDispatcherDecorator Unit Tests")
class MeteringCallControlDispatcherDecoratorTest {

    @Mock private CallControlDispatcherPort delegate;

    private SimpleMeterRegistry meterRegistry;
    private MeteringCallControlDispatcherDecorator decorator;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        decorator = new MeteringCallControlDispatcherDecorator(delegate, meterRegistry);
    }

    @Test
    @DisplayName("Increments voicepulse_bargein_events_total only on BargeInInterrupt")
    void dispatch_countsBargeInOnly() {
        BargeInInterrupt bargeIn = Instancio.create(BargeInInterrupt.class);
        CallStarted started = Instancio.create(CallStarted.class);

        decorator.dispatch(bargeIn);
        decorator.dispatch(started);

        verify(delegate).dispatch(bargeIn);
        verify(delegate).dispatch(started);

        Counter counter = meterRegistry.find("voicepulse_bargein_events_total").counter();
        assertThat(counter).isNotNull();
        assertThat(counter.count()).isEqualTo(1.0);
    }
}
