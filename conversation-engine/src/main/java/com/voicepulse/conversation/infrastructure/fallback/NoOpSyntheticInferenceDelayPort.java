package com.voicepulse.conversation.infrastructure.fallback;

import com.voicepulse.conversation.domain.ports.outbound.SyntheticInferenceDelayPort;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

/**
 * Null Object fallback implementation of {@link SyntheticInferenceDelayPort} used when {@code
 * AI_MODE} is not {@code mock} or synthetic latency injection is not configured.
 */
@Fallback
@Component
public class NoOpSyntheticInferenceDelayPort implements SyntheticInferenceDelayPort {

    @Override
    public void applySyntheticDelay() {
        // Intentional no-op fallback
    }

    @Override
    public boolean shouldTriggerOnVadTurnBoundary() {
        return false;
    }
}
