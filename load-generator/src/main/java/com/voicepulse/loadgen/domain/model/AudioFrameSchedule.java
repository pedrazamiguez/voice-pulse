package com.voicepulse.loadgen.domain.model;

/**
 * Defines the cyclic speech-burst and silence-pause cadence for synthetic callers.
 *
 * @param speechBurstFrames consecutive speech frames per cycle ({@code >= 1})
 * @param silencePauseFrames consecutive silence frames per cycle ({@code >= 0})
 */
public record AudioFrameSchedule(int speechBurstFrames, int silencePauseFrames) {

    public AudioFrameSchedule {
        if (speechBurstFrames < 1) {
            throw new IllegalArgumentException(
                    "speechBurstFrames must be >= 1: " + speechBurstFrames);
        }
        if (silencePauseFrames < 0) {
            throw new IllegalArgumentException(
                    "silencePauseFrames must be >= 0: " + silencePauseFrames);
        }
    }

    /** Returns total frame count in one speech+silence cadence cycle. */
    public int cycleLength() {
        return speechBurstFrames + silencePauseFrames;
    }
}
