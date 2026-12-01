package com.voicepulse.conversation.infrastructure.metrics;

import com.voicepulse.conversation.domain.ports.outbound.CallControlDispatcherPort;
import com.voicepulse.shared.event.BargeInInterrupt;
import com.voicepulse.shared.event.CallControlEnvelope;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Objects;

/**
 * Micrometer decorator around {@link CallControlDispatcherPort} counting caller barge-in
 * interruption signaling events.
 */
public class MeteringCallControlDispatcherDecorator implements CallControlDispatcherPort {

    private static final String METRIC_BARGEIN_EVENTS = "voicepulse_bargein_events_total";

    private final CallControlDispatcherPort delegate;
    private final Counter bargeInCounter;

    /**
     * Creates a metering decorator wrapping {@link CallControlDispatcherPort}.
     *
     * @param delegate underlying call control dispatcher
     * @param meterRegistry Micrometer registry for recording barge-in counters
     */
    public MeteringCallControlDispatcherDecorator(
            CallControlDispatcherPort delegate, MeterRegistry meterRegistry) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
        this.bargeInCounter =
                Counter.builder(METRIC_BARGEIN_EVENTS)
                        .description("Total count of caller interruptions detected")
                        .register(meterRegistry);
    }

    @Override
    public void dispatch(CallControlEnvelope envelope) {
        if (envelope instanceof BargeInInterrupt) {
            bargeInCounter.increment();
        }
        delegate.dispatch(envelope);
    }

    /** Returns the underlying {@link CallControlDispatcherPort} delegate. */
    public CallControlDispatcherPort delegate() {
        return delegate;
    }
}
