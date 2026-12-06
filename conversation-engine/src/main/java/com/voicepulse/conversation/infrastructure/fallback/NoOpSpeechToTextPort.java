package com.voicepulse.conversation.infrastructure.fallback;

import com.voicepulse.conversation.domain.ports.outbound.SpeechToTextPort;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.util.Objects;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

/**
 * Fallback no-op implementation of {@link SpeechToTextPort} (Null Object Pattern).
 *
 * <p>Registered as a Spring {@link Fallback} bean so that concrete STT adapters supersede it
 * automatically when enabled.
 */
@Slf4j
@Fallback
@Component
public class NoOpSpeechToTextPort implements SpeechToTextPort {

    @Override
    public Optional<String> transcribe(CallId callId, byte[] pcmAudio, AudioFormat format) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(pcmAudio, "pcmAudio cannot be null");
        Objects.requireNonNull(format, "format cannot be null");
        log.debug(
                "No-op SpeechToTextPort.transcribe: callId={}, bytes={}, format={}",
                callId,
                pcmAudio.length,
                format);
        return Optional.empty();
    }
}
