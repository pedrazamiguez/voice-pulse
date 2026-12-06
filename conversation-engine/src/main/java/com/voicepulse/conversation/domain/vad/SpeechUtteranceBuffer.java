package com.voicepulse.conversation.domain.vad;

import com.voicepulse.shared.model.AudioFormat;
import java.io.ByteArrayOutputStream;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Pure domain, thread-safe per-call PCM utterance accumulator.
 *
 * <p>Enforces a minimum speech-energy noise gate, rejects isolated sub-onset transient clicks,
 * preserves brief inter-word silence pauses when speech resumes, strips trailing silence on {@link
 * #drain()}, and enforces a strict maximum utterance duration byte cap to bound per-call heap
 * memory.
 */
public class SpeechUtteranceBuffer {

    private final ReentrantLock lock = new ReentrantLock();
    private final SpeechUtteranceBufferConfig config;
    private final ByteArrayOutputStream pcmBuffer = new ByteArrayOutputStream();
    private final ByteArrayOutputStream pendingSilenceBuffer = new ByteArrayOutputStream();

    private AudioFormat activeFormat;
    private int speechFrameCount;
    private double peakRmsEnergy;
    private boolean truncated;

    /** Constructs a buffer with default telephony utterance configuration. */
    public SpeechUtteranceBuffer() {
        this(SpeechUtteranceBufferConfig.defaultConfig());
    }

    /**
     * Constructs a buffer with the given configuration.
     *
     * @param config buffer threshold and duration bounds
     */
    public SpeechUtteranceBuffer(SpeechUtteranceBufferConfig config) {
        this.config = Objects.requireNonNull(config, "config cannot be null");
    }

    /**
     * Appends an evaluated PCM frame to the utterance buffer if it passes the speech gate or stages
     * a candidate inter-word silence pause after speech onset.
     *
     * @param pcmData raw signed 16-bit LE PCM bytes
     * @param format acoustic format of {@code pcmData}
     * @param vadResult VAD evaluation result for this frame
     * @return {@code true} if active speech was buffered into the utterance, {@code false} if
     *     rejected by the noise gate or dropped due to capacity limits
     */
    public boolean append(byte[] pcmData, AudioFormat format, VadEvaluationResult vadResult) {
        Objects.requireNonNull(pcmData, "pcmData cannot be null");
        Objects.requireNonNull(format, "format cannot be null");
        Objects.requireNonNull(vadResult, "vadResult cannot be null");

        if (pcmData.length == 0) {
            throw new IllegalArgumentException("pcmData must be non-empty");
        }
        if (pcmData.length % format.bytesPerSample() != 0) {
            throw new IllegalArgumentException(
                    "pcmData is not sample-aligned: length "
                            + pcmData.length
                            + " not divisible by "
                            + format.bytesPerSample());
        }

        lock.lock();
        try {
            if (this.activeFormat == null) {
                this.activeFormat = format;
            } else if (!this.activeFormat.equals(format)) {
                throw new IllegalArgumentException(
                        "AudioFormat mismatch: expected " + this.activeFormat + ", got " + format);
            }

            boolean isSpeechFrame =
                    vadResult.speechDetected()
                            && vadResult.rmsEnergy() >= config.minSpeechEnergyThreshold();

            if (!isSpeechFrame) {
                return handleNonSpeechFrame(pcmData, format);
            }

            return handleSpeechFrame(pcmData, format, vadResult.rmsEnergy());
        } finally {
            lock.unlock();
        }
    }

    /**
     * Strips any unconfirmed trailing silence and drains the accumulated utterance if speech onset
     * was confirmed ({@code speechFrameCount >= minSpeechFrames}).
     *
     * @return drained {@link BufferedUtterance}, or empty if no valid speech was buffered
     */
    public Optional<BufferedUtterance> drain() {
        lock.lock();
        try {
            pendingSilenceBuffer.reset();
            if (speechFrameCount < config.minSpeechFrames()
                    || pcmBuffer.size() == 0
                    || activeFormat == null) {
                resetInternal();
                return Optional.empty();
            }

            BufferedUtterance utterance =
                    new BufferedUtterance(
                            pcmBuffer.toByteArray(),
                            activeFormat,
                            speechFrameCount,
                            peakRmsEnergy,
                            truncated);
            resetInternal();
            return Optional.of(utterance);
        } finally {
            lock.unlock();
        }
    }

    /** Discards all buffered PCM frames and resets all counters and format state. */
    public void clear() {
        lock.lock();
        try {
            resetInternal();
        } finally {
            lock.unlock();
        }
    }

    /** Returns currently buffered confirmed PCM bytes (excluding trailing silence). */
    public int bufferedBytes() {
        lock.lock();
        try {
            return pcmBuffer.size();
        } finally {
            lock.unlock();
        }
    }

    /** Returns count of active speech frames accumulated in the current utterance. */
    public int speechFrameCount() {
        lock.lock();
        try {
            return speechFrameCount;
        } finally {
            lock.unlock();
        }
    }

    /** Indicates whether the current utterance hit the maximum duration cap. */
    public boolean isTruncated() {
        lock.lock();
        try {
            return truncated;
        } finally {
            lock.unlock();
        }
    }

    /** Returns {@code true} if no confirmed PCM bytes are currently buffered. */
    public boolean isEmpty() {
        lock.lock();
        try {
            return pcmBuffer.size() == 0;
        } finally {
            lock.unlock();
        }
    }

    private boolean handleNonSpeechFrame(byte[] pcmData, AudioFormat format) {
        if (speechFrameCount == 0) {
            this.activeFormat = null;
            return false;
        }
        if (speechFrameCount < config.minSpeechFrames()) {
            resetInternal();
            return false;
        }

        int maxBytes = maxUtteranceBytes(format);
        int maxSilenceBytes = maxInterWordSilenceBytes(format);
        int remainingTotal = maxBytes - pcmBuffer.size() - pendingSilenceBuffer.size();
        int remainingSilence = maxSilenceBytes - pendingSilenceBuffer.size();
        int toStage =
                alignToSample(
                        Math.min(pcmData.length, Math.min(remainingTotal, remainingSilence)),
                        format);
        if (toStage > 0) {
            pendingSilenceBuffer.write(pcmData, 0, toStage);
        }
        return false;
    }

    private boolean handleSpeechFrame(byte[] pcmData, AudioFormat format, double rmsEnergy) {
        int maxBytes = maxUtteranceBytes(format);
        int remaining = maxBytes - pcmBuffer.size();
        if (remaining <= 0) {
            this.truncated = true;
            pendingSilenceBuffer.reset();
            return false;
        }

        if (pendingSilenceBuffer.size() > 0) {
            byte[] pendingSilence = pendingSilenceBuffer.toByteArray();
            int silenceToWrite = alignToSample(Math.min(pendingSilence.length, remaining), format);
            if (silenceToWrite > 0) {
                pcmBuffer.write(pendingSilence, 0, silenceToWrite);
            }
            pendingSilenceBuffer.reset();
            remaining = maxBytes - pcmBuffer.size();
            if (silenceToWrite < pendingSilence.length || remaining <= 0) {
                this.truncated = true;
                return false;
            }
        }

        int speechToWrite = alignToSample(Math.min(pcmData.length, remaining), format);
        if (speechToWrite <= 0) {
            this.truncated = true;
            return false;
        }

        pcmBuffer.write(pcmData, 0, speechToWrite);
        this.speechFrameCount++;
        this.peakRmsEnergy = Math.max(this.peakRmsEnergy, rmsEnergy);
        if (speechToWrite < pcmData.length) {
            this.truncated = true;
        }
        return true;
    }

    private void resetInternal() {
        pcmBuffer.reset();
        pendingSilenceBuffer.reset();
        this.activeFormat = null;
        this.speechFrameCount = 0;
        this.peakRmsEnergy = 0.0;
        this.truncated = false;
    }

    private int maxUtteranceBytes(AudioFormat format) {
        long rawBytes = (config.maxUtteranceDurationMs() * format.bytesPerSecond()) / 1000L;
        int sampleAligned = alignToSample((int) Math.min(Integer.MAX_VALUE, rawBytes), format);
        return Math.max(format.bytesPerSample(), sampleAligned);
    }

    private int maxInterWordSilenceBytes(AudioFormat format) {
        long rawBytes = (config.maxInterWordSilenceMs() * format.bytesPerSecond()) / 1000L;
        return alignToSample((int) Math.min(Integer.MAX_VALUE, Math.max(0L, rawBytes)), format);
    }

    private static int alignToSample(int byteCount, AudioFormat format) {
        if (byteCount <= 0) {
            return 0;
        }
        int bytesPerSample = format.bytesPerSample();
        return (byteCount / bytesPerSample) * bytesPerSample;
    }
}
