package com.voicepulse.conversation.domain.vad;

import com.voicepulse.shared.model.AudioChunk;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Sliding window evaluator detecting speech onset filtering and 500 ms contiguous trailing silence
 * marking caller turn completion.
 *
 * <p>Coordinates DSP frame energy analysis with an exhaustive conversational turn state machine.
 */
public class TrailingSilenceEvaluator {

    private final ReentrantLock lock = new ReentrantLock();
    private final VoiceActivityDetector detector;
    private final VadThresholdConfig config;
    private TrailingSilenceState state;
    private int completedTurnCount;

    /** Constructs evaluator with default detector and thresholds. */
    public TrailingSilenceEvaluator() {
        this(new VoiceActivityDetector());
    }

    /**
     * Constructs evaluator with specified DSP detector.
     *
     * @param detector voice activity detector instance
     */
    public TrailingSilenceEvaluator(VoiceActivityDetector detector) {
        this.detector = Objects.requireNonNull(detector, "detector cannot be null");
        this.config = detector.config();
        this.state = new TrailingSilenceState.AwaitingSpeech(0);
        this.completedTurnCount = 0;
    }

    /**
     * Evaluates an incoming audio frame and advances the conversational turn state machine.
     *
     * @param pcmData raw signed 16-bit LE PCM byte array
     * @return evaluation result with frame metrics and turn boundary indicator
     */
    public VadEvaluationResult evaluate(byte[] pcmData) {
        lock.lock();
        try {
            double rms = detector.calculateRms(pcmData);
            double probability = detector.calculateSpeechProbability(rms);
            boolean speech = detector.isSpeech(rms);

            long silenceMs;
            boolean turnBoundary;

            switch (this.state) {
                case TrailingSilenceState.AwaitingSpeech awaiting -> {
                    if (speech) {
                        int observed = awaiting.speechFramesObserved() + 1;
                        if (observed >= config.minSpeechFrames()) {
                            this.state = new TrailingSilenceState.InSpeech(0L);
                        } else {
                            this.state = new TrailingSilenceState.AwaitingSpeech(observed);
                        }
                    } else {
                        this.state = new TrailingSilenceState.AwaitingSpeech(0);
                    }
                    silenceMs = 0L;
                    turnBoundary = false;
                }
                case TrailingSilenceState.InSpeech inSpeech -> {
                    if (speech) {
                        this.state = new TrailingSilenceState.InSpeech(0L);
                        silenceMs = 0L;
                        turnBoundary = false;
                    } else {
                        long newSilence = inSpeech.trailingSilenceMs() + config.frameDurationMs();
                        silenceMs = newSilence;
                        if (newSilence >= config.silenceThresholdMs()) {
                            this.state = new TrailingSilenceState.TurnComplete(newSilence);
                            this.completedTurnCount++;
                            turnBoundary = true;
                        } else {
                            this.state = new TrailingSilenceState.InSpeech(newSilence);
                            turnBoundary = false;
                        }
                    }
                }
                case TrailingSilenceState.TurnComplete complete -> {
                    long newSilence = complete.finalSilenceDurationMs() + config.frameDurationMs();
                    this.state = new TrailingSilenceState.TurnComplete(newSilence);
                    silenceMs = newSilence;
                    turnBoundary = true;
                }
            }

            return new VadEvaluationResult(rms, probability, speech, silenceMs, turnBoundary);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Evaluates an incoming {@link AudioChunk} domain record.
     *
     * @param chunk monotonic audio chunk envelope
     * @return evaluation result
     * @throws NullPointerException if chunk is null
     */
    public VadEvaluationResult evaluate(AudioChunk chunk) {
        Objects.requireNonNull(chunk, "chunk cannot be null");
        return evaluate(chunk.pcmData());
    }

    /** Resets the evaluator to {@link TrailingSilenceState.AwaitingSpeech} for the next turn. */
    public void reset() {
        lock.lock();
        try {
            this.state = new TrailingSilenceState.AwaitingSpeech(0);
        } finally {
            lock.unlock();
        }
    }

    /** Returns current turn state. */
    public TrailingSilenceState state() {
        lock.lock();
        try {
            return this.state;
        } finally {
            lock.unlock();
        }
    }

    /** Indicates whether caller turn completion has been reached. */
    public boolean isTurnComplete() {
        lock.lock();
        try {
            return this.state instanceof TrailingSilenceState.TurnComplete;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns cumulative count of completed conversational turn boundaries across resets.
     *
     * @return count of completed turns detected
     */
    public int completedTurnCount() {
        lock.lock();
        try {
            return this.completedTurnCount;
        } finally {
            lock.unlock();
        }
    }

    /** Returns underlying threshold configuration. */
    public VadThresholdConfig config() {
        return this.config;
    }

    /** Returns underlying DSP detector. */
    public VoiceActivityDetector detector() {
        return this.detector;
    }
}
