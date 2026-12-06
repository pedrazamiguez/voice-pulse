package com.voicepulse.conversation.domain.ports.outbound;

import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.util.Optional;

/**
 * Driven (outbound) port for converting buffered caller PCM audio into text transcripts.
 *
 * <p>Implementations must execute blocking speech recognition calls off Netty/Kafka event loops
 * (e.g., via Java 21 Virtual Threads).
 */
public interface SpeechToTextPort {

    /**
     * Transcribes a bounded utterance of raw PCM audio into text.
     *
     * @param callId unique call identifier
     * @param pcmAudio raw PCM audio samples
     * @param format acoustic format of {@code pcmAudio}
     * @return transcribed utterance if speech was recognized, or empty if silent/unintelligible
     */
    Optional<String> transcribe(CallId callId, byte[] pcmAudio, AudioFormat format);
}
