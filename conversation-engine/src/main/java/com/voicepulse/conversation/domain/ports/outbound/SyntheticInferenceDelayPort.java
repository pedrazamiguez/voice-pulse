package com.voicepulse.conversation.domain.ports.outbound;

/**
 * Outbound port for applying configurable synthetic inference latency/jitter during {@code
 * AI_MODE=mock} load benchmarks and optionally triggering mock dialog turns on VAD turn boundaries.
 */
public interface SyntheticInferenceDelayPort {

    /**
     * Applies synthetic inference delay on the calling worker thread. Implementations MUST NOT
     * block non-blocking event-loop threads.
     */
    void applySyntheticDelay();

    /**
     * Indicates whether a VAD turn boundary detected during audio chunk processing should trigger a
     * synthetic {@code processTurn} invocation on the pinned audio worker thread.
     *
     * @return {@code true} if VAD turn boundaries should invoke the dialog processor
     */
    boolean shouldTriggerOnVadTurnBoundary();
}
