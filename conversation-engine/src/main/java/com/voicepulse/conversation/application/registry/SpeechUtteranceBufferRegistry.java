package com.voicepulse.conversation.application.registry;

import com.voicepulse.conversation.domain.vad.BufferedUtterance;
import com.voicepulse.conversation.domain.vad.SpeechUtteranceBuffer;
import com.voicepulse.conversation.domain.vad.SpeechUtteranceBufferConfig;
import com.voicepulse.conversation.domain.vad.VadEvaluationResult;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Thread-safe SRP registry managing per-call {@link SpeechUtteranceBuffer} lifecycles.
 *
 * <p>Decouples bounded audio frame accumulation and cleanup on barge-in or hangup from {@link
 * ConversationSessionRegistry}.
 */
@Component
@RequiredArgsConstructor
public class SpeechUtteranceBufferRegistry {

    private static final String CALL_ID_NON_NULL = "callId cannot be null";

    private final @NonNull SpeechUtteranceBufferConfig bufferConfig;
    private final ConcurrentHashMap<CallId, SpeechUtteranceBuffer> buffers =
            new ConcurrentHashMap<>(4096);

    /**
     * Records an evaluated PCM audio frame into the call's utterance buffer.
     *
     * @param callId unique call identifier
     * @param pcmData raw signed 16-bit LE PCM bytes
     * @param format acoustic format of {@code pcmData}
     * @param vadResult VAD evaluation result for the frame
     * @return {@code true} if active speech was buffered into the utterance
     */
    public boolean recordFrame(
            CallId callId, byte[] pcmData, AudioFormat format, VadEvaluationResult vadResult) {
        Objects.requireNonNull(callId, CALL_ID_NON_NULL);
        Objects.requireNonNull(pcmData, "pcmData cannot be null");
        Objects.requireNonNull(format, "format cannot be null");
        Objects.requireNonNull(vadResult, "vadResult cannot be null");

        SpeechUtteranceBuffer buffer =
                buffers.computeIfAbsent(callId, id -> new SpeechUtteranceBuffer(bufferConfig));
        return buffer.append(pcmData, format, vadResult);
    }

    /**
     * Drains the accumulated speech utterance for the given call, stripping trailing silence.
     *
     * @param callId unique call identifier
     * @return drained {@link BufferedUtterance}, or empty if no valid speech was buffered
     */
    public Optional<BufferedUtterance> drainUtterance(CallId callId) {
        Objects.requireNonNull(callId, CALL_ID_NON_NULL);
        SpeechUtteranceBuffer buffer = buffers.get(callId);
        return (buffer != null) ? buffer.drain() : Optional.empty();
    }

    /**
     * Clears any buffered speech for the given call without evicting the buffer instance (e.g. on
     * barge-in).
     *
     * @param callId unique call identifier
     */
    public void clear(CallId callId) {
        Objects.requireNonNull(callId, CALL_ID_NON_NULL);
        SpeechUtteranceBuffer buffer = buffers.get(callId);
        if (buffer != null) {
            buffer.clear();
        }
    }

    /**
     * Clears and evicts the utterance buffer for a terminated call.
     *
     * @param callId unique call identifier
     */
    public void remove(CallId callId) {
        Objects.requireNonNull(callId, CALL_ID_NON_NULL);
        SpeechUtteranceBuffer removed = buffers.remove(callId);
        if (removed != null) {
            removed.clear();
        }
    }

    /** Returns the number of active per-call utterance buffers currently tracked. */
    public int activeBufferCount() {
        return buffers.size();
    }
}
