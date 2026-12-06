package com.voicepulse.conversation.infrastructure.stt;

import com.voicepulse.conversation.domain.ports.outbound.SpeechToTextPort;
import com.voicepulse.conversation.domain.vad.VoiceActivityDetector;
import com.voicepulse.conversation.infrastructure.stt.config.SttClientProperties;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.util.Objects;
import java.util.Optional;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Deterministic zero-network Speech-to-Text adapter for offline testing and load benchmarks.
 *
 * <p>Returns {@link Optional#empty()} when {@code voicepulse.conversation.stt.mock-transcript} is
 * blank (the default) or when the buffered PCM frame does not contain active speech energy.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "voicepulse.conversation.stt",
        name = "mode",
        havingValue = "mock",
        matchIfMissing = true)
public class MockSttAdapter implements SpeechToTextPort {

    private final @NonNull SttClientProperties properties;
    private final VoiceActivityDetector voiceActivityDetector = new VoiceActivityDetector();

    @Override
    public Optional<String> transcribe(CallId callId, byte[] pcmAudio, AudioFormat format) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(pcmAudio, "pcmAudio cannot be null");
        Objects.requireNonNull(format, "format cannot be null");

        if (properties.mockTranscript().isBlank() || pcmAudio.length == 0) {
            return Optional.empty();
        }
        if (pcmAudio.length % format.bytesPerSample() != 0) {
            log.debug(
                    "Ignoring unaligned PCM frame in MockSttAdapter: callId={}, bytes={}",
                    callId,
                    pcmAudio.length);
            return Optional.empty();
        }

        if (!voiceActivityDetector.isSpeech(pcmAudio)) {
            return Optional.empty();
        }

        log.debug(
                "MockSttAdapter returning configured transcript: callId={}, bytes={}",
                callId,
                pcmAudio.length);
        return Optional.of(properties.mockTranscript());
    }
}
