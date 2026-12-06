package com.voicepulse.conversation.infrastructure.fallback;

import com.voicepulse.conversation.domain.ports.outbound.TextToSpeechPort;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

/**
 * Fallback no-op implementation of {@link TextToSpeechPort} (Null Object Pattern).
 *
 * <p>Registered as a Spring {@link Fallback} bean so that concrete TTS adapters supersede it
 * automatically when enabled.
 */
@Slf4j
@Fallback
@Component
public class NoOpTextToSpeechPort implements TextToSpeechPort {

    @Override
    public byte[] synthesize(CallId callId, String text, AudioFormat targetFormat) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(text, "text cannot be null");
        Objects.requireNonNull(targetFormat, "targetFormat cannot be null");
        log.debug(
                "No-op TextToSpeechPort.synthesize: callId={}, textLength={}, targetFormat={}",
                callId,
                text.length(),
                targetFormat);
        return new byte[0];
    }
}
