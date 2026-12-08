package com.voicepulse.conversation.domain.vad;

import com.voicepulse.conversation.domain.statemachine.CallSessionState;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Pure domain, thread-safe per-call barge-in gate preventing premature interruption of bot speech
 * by initial microphone-open transients or isolated single-frame acoustic clicks.
 *
 * <p>Enforces two independent guards:
 *
 * <ol>
 *   <li>A configurable grace period following {@link CallSessionState.Greeting} entry during which
 *       all candidate barge-in speech is suppressed (including clock-skewed frames preceding {@code
 *       greetedAt}).
 *   <li>A sustained-frame onset requirement requiring {@code minConsecutiveSpeechFrames} contiguous
 *       qualifying speech frames before confirming a barge-in interruption.
 * </ol>
 */
public class BargeInGate {

    private final ReentrantLock lock = new ReentrantLock();
    private final BargeInGateConfig config;
    private int consecutiveSpeechFrames;

    /** Constructs a barge-in gate using default telephony configuration. */
    public BargeInGate() {
        this(BargeInGateConfig.defaultConfig());
    }

    /**
     * Constructs a barge-in gate with the specified configuration.
     *
     * @param config pure domain barge-in gate configuration
     */
    public BargeInGate(BargeInGateConfig config) {
        this.config = Objects.requireNonNull(config, "config cannot be null");
    }

    /**
     * Determines whether {@code chunkTimestamp} falls inside the active greeting grace period.
     *
     * <p>Returns {@code false} for all non-{@link CallSessionState.Greeting} states or when {@code
     * greetingGracePeriodMs} is zero. Frames arriving with clock skew slightly prior to {@code
     * greetedAt} are treated as within the active grace window when a positive grace period is
     * configured.
     *
     * @param sessionState current call session lifecycle state
     * @param chunkTimestamp timestamp of the evaluated audio chunk
     * @return {@code true} if the chunk falls within the greeting grace period
     */
    public boolean isWithinGracePeriod(CallSessionState sessionState, Instant chunkTimestamp) {
        Objects.requireNonNull(sessionState, "sessionState cannot be null");
        Objects.requireNonNull(chunkTimestamp, "chunkTimestamp cannot be null");

        if (config.greetingGracePeriodMs() == 0L) {
            return false;
        }
        if (!(sessionState instanceof CallSessionState.Greeting(Instant greetedAt))) {
            return false;
        }

        long elapsedMs = Duration.between(greetedAt, chunkTimestamp).toMillis();
        return elapsedMs < config.greetingGracePeriodMs();
    }

    /**
     * Evaluates a single-frame barge-in detection result against the greeting grace period and
     * sustained consecutive speech onset threshold.
     *
     * @param evaluation per-frame barge-in evaluation result
     * @param sessionState current call session lifecycle state
     * @param chunkTimestamp timestamp of the evaluated audio chunk
     * @return {@code true} only when outside the grace period and sustained speech onset has
     *     reached {@link BargeInGateConfig#minConsecutiveSpeechFrames()}
     */
    public boolean evaluate(
            BargeInEvaluationResult evaluation,
            CallSessionState sessionState,
            Instant chunkTimestamp) {
        Objects.requireNonNull(evaluation, "evaluation cannot be null");
        Objects.requireNonNull(sessionState, "sessionState cannot be null");
        Objects.requireNonNull(chunkTimestamp, "chunkTimestamp cannot be null");

        lock.lock();
        try {
            if (isWithinGracePeriod(sessionState, chunkTimestamp)) {
                consecutiveSpeechFrames = 0;
                return false;
            }

            boolean qualifiesAsSpeech =
                    evaluation.bargeInDetected()
                            && evaluation.rmsEnergy() >= config.minEnergyThreshold();
            if (!qualifiesAsSpeech) {
                consecutiveSpeechFrames = 0;
                return false;
            }

            consecutiveSpeechFrames++;
            return consecutiveSpeechFrames >= config.minConsecutiveSpeechFrames();
        } finally {
            lock.unlock();
        }
    }

    /** Resets the consecutive speech frame counter to zero. */
    public void reset() {
        lock.lock();
        try {
            consecutiveSpeechFrames = 0;
        } finally {
            lock.unlock();
        }
    }

    /** Returns the current count of consecutive qualifying speech frames observed. */
    public int consecutiveSpeechFrames() {
        lock.lock();
        try {
            return consecutiveSpeechFrames;
        } finally {
            lock.unlock();
        }
    }

    /** Returns the immutable configuration governing this gate. */
    public BargeInGateConfig config() {
        return config;
    }
}
