package com.voicepulse.conversation.infrastructure.metrics;

import com.voicepulse.conversation.domain.model.DialogTurnResult;
import com.voicepulse.conversation.domain.ports.outbound.ConversationDialogProcessorPort;
import com.voicepulse.conversation.domain.statemachine.ConversationSession;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Micrometer decorator around {@link ConversationDialogProcessorPort} recording LLM inference
 * duration and Time-to-First-Audio (TTFA) turn latency distributions.
 */
public class MeteringConversationDialogDecorator implements ConversationDialogProcessorPort {

    private static final String METRIC_LLM_INFERENCE = "voicepulse_llm_inference_seconds";
    private static final String METRIC_TTFA = "voicepulse_ttfa_seconds";

    private final ConversationDialogProcessorPort delegate;
    private final Timer llmInferenceTimer;
    private final Timer ttfaTimer;

    /**
     * Creates a metering decorator wrapping {@link ConversationDialogProcessorPort}.
     *
     * @param delegate underlying dialog processor (mock, live, or fallback)
     * @param meterRegistry Micrometer registry for recording turn latency timers
     */
    public MeteringConversationDialogDecorator(
            ConversationDialogProcessorPort delegate, MeterRegistry meterRegistry) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
        this.llmInferenceTimer =
                Timer.builder(METRIC_LLM_INFERENCE)
                        .description("Turn generation time in the Conversation Engine")
                        .register(meterRegistry);
        this.ttfaTimer =
                Timer.builder(METRIC_TTFA)
                        .description("Latency distribution of conversational turn responses")
                        .register(meterRegistry);
    }

    @Override
    public DialogTurnResult processTurn(
            ConversationSession session, String utterance, Instant timestamp) {
        long startNanos = System.nanoTime();
        try {
            DialogTurnResult result = delegate.processTurn(session, utterance, timestamp);
            long elapsedNanos = System.nanoTime() - startNanos;
            ttfaTimer.record(elapsedNanos, TimeUnit.NANOSECONDS);
            return result;
        } finally {
            llmInferenceTimer.record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
        }
    }

    /** Returns the underlying {@link ConversationDialogProcessorPort} delegate. */
    public ConversationDialogProcessorPort delegate() {
        return delegate;
    }
}
