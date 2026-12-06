package com.voicepulse.conversation.infrastructure.ai;

import com.voicepulse.conversation.domain.ports.outbound.SyntheticInferenceDelayPort;
import com.voicepulse.conversation.infrastructure.ai.config.MockAiLatencyProperties;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.scheduler.NonBlocking;

/**
 * Mock-mode adapter implementing {@link SyntheticInferenceDelayPort} with configurable uniform
 * latency jitter and a fail-fast guard against blocking Reactor/Netty {@link NonBlocking}
 * event-loop threads.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "voicepulse.conversation.ai",
        name = "mode",
        havingValue = "mock",
        matchIfMissing = true)
public class ConfigurableSyntheticInferenceDelayAdapter implements SyntheticInferenceDelayPort {

    private final @NonNull MockAiLatencyProperties properties;

    @Override
    public void applySyntheticDelay() {
        if (Thread.currentThread() instanceof NonBlocking) {
            throw new IllegalStateException(
                    "Synthetic inference delay must not execute on non-blocking event-loop thread: "
                            + Thread.currentThread().getName());
        }

        long maxNanos = properties.maxLatency().toNanos();
        if (maxNanos <= 0L) {
            return;
        }

        long minNanos = properties.minLatency().toNanos();
        long delayNanos =
                (minNanos == maxNanos)
                        ? minNanos
                        : ThreadLocalRandom.current().nextLong(minNanos, maxNanos + 1L);
        if (delayNanos <= 0L) {
            return;
        }

        try {
            TimeUnit.NANOSECONDS.sleep(delayNanos);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean shouldTriggerOnVadTurnBoundary() {
        return properties.triggerOnVadTurnBoundary();
    }
}
