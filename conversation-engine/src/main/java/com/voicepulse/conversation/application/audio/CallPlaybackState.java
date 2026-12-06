package com.voicepulse.conversation.application.audio;

import java.util.Objects;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Lock-free per-call outbound playback epoch tracker using monotonic turn identifiers and atomic
 * task references.
 *
 * <p>Avoids {@code synchronized} blocks on Virtual Thread execution paths so barge-in cancellation
 * and session termination immediately invalidate in-flight synthesis or chunk emission without
 * carrier-thread pinning.
 */
public class CallPlaybackState {

    private final AtomicLong turnSequence = new AtomicLong(0L);
    private final AtomicLong activeTurnId = new AtomicLong(0L);
    private final AtomicLong cancelledThroughTurnId = new AtomicLong(0L);
    private final AtomicReference<Future<?>> activeTask = new AtomicReference<>();

    /**
     * Advances the monotonic turn identifier for this call, superseding and cancelling any prior
     * in-flight outbound playback task.
     *
     * @return newly allocated monotonic turn identifier (>= 1)
     */
    public long beginTurn() {
        long nextTurnId = turnSequence.incrementAndGet();
        activeTurnId.accumulateAndGet(nextTurnId, Math::max);
        Future<?> previous = activeTask.getAndSet(null);
        if (previous != null) {
            previous.cancel(true);
        }
        return nextTurnId;
    }

    /**
     * Associates an asynchronous streaming task with {@code turnId}, cancelling it immediately if
     * the turn was already cancelled or superseded.
     *
     * @param turnId turn identifier issued by {@link #beginTurn()}
     * @param task submitted Virtual Thread future
     */
    public void attachTask(long turnId, Future<?> task) {
        Objects.requireNonNull(task, "task cannot be null");
        if (task.isDone()) {
            return;
        }
        if (!isTurnActive(turnId)) {
            task.cancel(true);
            return;
        }
        Future<?> previous = activeTask.getAndSet(task);
        if (previous != null && previous != task) {
            previous.cancel(true);
        }
        if (!isTurnActive(turnId) && activeTask.compareAndSet(task, null)) {
            task.cancel(true);
        } else if (task.isDone()) {
            activeTask.compareAndSet(task, null);
        }
    }

    /**
     * Clears the tracked task reference once {@code turnId} completes normally without cancelling
     * newer turns.
     *
     * @param turnId completed turn identifier
     */
    public void clearTaskIfCurrent(long turnId) {
        if (activeTurnId.get() == turnId) {
            activeTask.set(null);
        }
    }

    /**
     * Checks whether {@code turnId} remains the current active, uncancelled outbound turn.
     *
     * @param turnId turn identifier to validate
     * @return {@code true} if emission may proceed for {@code turnId}
     */
    public boolean isTurnActive(long turnId) {
        return turnId > 0L && activeTurnId.get() == turnId && cancelledThroughTurnId.get() < turnId;
    }

    /**
     * Immediately invalidates all turns issued up to this instant and interrupts any active task.
     *
     * @return {@code true} if an active uncancelled turn or running task was interrupted
     */
    public boolean cancelActiveTurn() {
        long latestIssued = turnSequence.get();
        long prevCancelled = cancelledThroughTurnId.getAndAccumulate(latestIssued, Math::max);
        Future<?> currentTask = activeTask.getAndSet(null);
        boolean interrupted = false;
        if (currentTask != null) {
            interrupted = currentTask.cancel(true);
        }
        return interrupted || (latestIssued > 0L && prevCancelled < latestIssued);
    }

    /** Returns the most recently started turn identifier (0 if no turn has started). */
    public long currentTurnId() {
        return activeTurnId.get();
    }
}
