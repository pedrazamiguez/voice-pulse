package com.voicepulse.conversation.application.audio;

import com.voicepulse.shared.model.CallId;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import org.springframework.stereotype.Component;

/**
 * Thread-safe registry tracking active outbound bot speech turns per {@link CallId} for immediate
 * barge-in cancellation and call-termination eviction.
 */
@Component
public class OutboundPlaybackRegistry {

    private final ConcurrentHashMap<CallId, CallPlaybackState> playbackStates =
            new ConcurrentHashMap<>();

    /**
     * Allocates a new monotonic outbound turn identifier for {@code callId}, cancelling any
     * superseded playback task.
     *
     * @param callId unique call identifier
     * @return newly issued monotonic turn identifier
     */
    public long beginTurn(CallId callId) {
        Objects.requireNonNull(callId, "callId cannot be null");
        return playbackStates
                .computeIfAbsent(callId, ignored -> new CallPlaybackState())
                .beginTurn();
    }

    /**
     * Registers the executing Virtual Thread future for {@code callId} and {@code turnId}.
     *
     * @param callId unique call identifier
     * @param turnId turn identifier returned by {@link #beginTurn(CallId)}
     * @param task submitted streaming task future
     */
    public void attachTask(CallId callId, long turnId, Future<?> task) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(task, "task cannot be null");
        CallPlaybackState state = playbackStates.get(callId);
        if (state == null) {
            task.cancel(true);
            return;
        }
        state.attachTask(turnId, task);
    }

    /**
     * Clears the completed task reference for {@code callId} if {@code turnId} is still current.
     *
     * @param callId unique call identifier
     * @param turnId completed turn identifier
     */
    public void clearTaskIfCurrent(CallId callId, long turnId) {
        Objects.requireNonNull(callId, "callId cannot be null");
        CallPlaybackState state = playbackStates.get(callId);
        if (state != null) {
            state.clearTaskIfCurrent(turnId);
        }
    }

    /**
     * Returns whether {@code turnId} is still the active, uncancelled outbound turn for {@code
     * callId}.
     *
     * @param callId unique call identifier
     * @param turnId turn identifier to validate
     * @return {@code true} if outbound frames for {@code turnId} may still be emitted
     */
    public boolean isTurnActive(CallId callId, long turnId) {
        Objects.requireNonNull(callId, "callId cannot be null");
        CallPlaybackState state = playbackStates.get(callId);
        return state != null && state.isTurnActive(turnId);
    }

    /**
     * Immediately invalidates the active turn for {@code callId} and interrupts any in-flight task.
     *
     * @param callId unique call identifier
     * @return {@code true} if an active turn or task was cancelled
     */
    public boolean cancelActiveTurn(CallId callId) {
        Objects.requireNonNull(callId, "callId cannot be null");
        CallPlaybackState state = playbackStates.get(callId);
        return state != null && state.cancelActiveTurn();
    }

    /**
     * Cancels any active playback and removes all per-call tracking state upon call termination.
     *
     * @param callId unique call identifier
     */
    public void evict(CallId callId) {
        Objects.requireNonNull(callId, "callId cannot be null");
        CallPlaybackState removed = playbackStates.remove(callId);
        if (removed != null) {
            removed.cancelActiveTurn();
        }
    }

    /** Returns the number of calls currently tracked in the playback registry. */
    public int activeCallCount() {
        return playbackStates.size();
    }
}
