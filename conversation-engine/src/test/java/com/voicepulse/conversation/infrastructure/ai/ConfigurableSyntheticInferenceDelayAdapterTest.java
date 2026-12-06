package com.voicepulse.conversation.infrastructure.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.conversation.infrastructure.ai.config.MockAiLatencyProperties;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import reactor.core.scheduler.Schedulers;

@DisplayName("ConfigurableSyntheticInferenceDelayAdapter Tests")
class ConfigurableSyntheticInferenceDelayAdapterTest {

    @Test
    @DisplayName("Zero maxLatency executes immediate fast path without sleeping")
    void zeroLatency_fastPath() {
        ConfigurableSyntheticInferenceDelayAdapter adapter =
                new ConfigurableSyntheticInferenceDelayAdapter(
                        new MockAiLatencyProperties(Duration.ZERO, Duration.ZERO, false));

        long startNanos = System.nanoTime();
        adapter.applySyntheticDelay();
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;

        assertThat(elapsedMs).isLessThan(10L);
        assertThat(adapter.shouldTriggerOnVadTurnBoundary()).isFalse();
    }

    @Test
    @DisplayName("Applies synthetic delay within configured [minLatency, maxLatency] bounds")
    void boundedJitterDelay_withinRange() {
        ConfigurableSyntheticInferenceDelayAdapter adapter =
                new ConfigurableSyntheticInferenceDelayAdapter(
                        new MockAiLatencyProperties(
                                Duration.ofMillis(20), Duration.ofMillis(40), true));

        long startNanos = System.nanoTime();
        adapter.applySyntheticDelay();
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;

        assertThat(elapsedMs).isGreaterThanOrEqualTo(15L);
        assertThat(elapsedMs).isLessThan(200L);
        assertThat(adapter.shouldTriggerOnVadTurnBoundary()).isTrue();
    }

    @Test
    @DisplayName("Preserves thread interrupt flag if interrupted during synthetic delay")
    void interruptedDuringDelay_preservesInterruptFlag() {
        ConfigurableSyntheticInferenceDelayAdapter adapter =
                new ConfigurableSyntheticInferenceDelayAdapter(
                        new MockAiLatencyProperties(
                                Duration.ofMillis(500), Duration.ofMillis(500), false));

        Thread.currentThread().interrupt();
        try {
            adapter.applySyntheticDelay();
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("Fails fast with IllegalStateException if invoked on Reactor NonBlocking thread")
    void nonBlockingThread_failsFast() {
        ConfigurableSyntheticInferenceDelayAdapter adapter =
                new ConfigurableSyntheticInferenceDelayAdapter(
                        new MockAiLatencyProperties(
                                Duration.ofMillis(10), Duration.ofMillis(20), false));

        AtomicReference<Throwable> failure = new AtomicReference<>();
        Schedulers.parallel()
                .schedule(
                        () -> {
                            try {
                                adapter.applySyntheticDelay();
                            } catch (Throwable t) {
                                failure.set(t);
                            }
                        });

        long deadline = System.currentTimeMillis() + 2_000L;
        while (failure.get() == null && System.currentTimeMillis() < deadline) {
            Thread.onSpinWait();
        }

        assertThat(failure.get())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("non-blocking event-loop thread");
    }
}
