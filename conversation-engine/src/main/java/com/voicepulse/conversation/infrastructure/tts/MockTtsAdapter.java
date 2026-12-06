package com.voicepulse.conversation.infrastructure.tts;

import com.voicepulse.conversation.domain.audio.PcmFrameChunker;
import com.voicepulse.conversation.domain.ports.outbound.TextToSpeechPort;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Deterministic zero-network Text-to-Speech adapter synthesizing 16-bit signed Little-Endian Mono
 * PCM sine-wave frames aligned to 20 ms telephony packet boundaries.
 */
@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "voicepulse.conversation.tts",
        name = "mode",
        havingValue = "mock",
        matchIfMissing = true)
public class MockTtsAdapter implements TextToSpeechPort {

    private static final double TONE_FREQUENCY_HZ = 440.0;
    private static final double TONE_AMPLITUDE = 6000.0;
    private static final int MIN_FRAMES = 5;
    private static final int MAX_FRAMES = 50;

    @Override
    public byte[] synthesize(CallId callId, String text, AudioFormat targetFormat) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(text, "text cannot be null");
        Objects.requireNonNull(targetFormat, "targetFormat cannot be null");

        String trimmed = text.trim();
        if (trimmed.isBlank()) {
            return new byte[0];
        }

        int frameSizeBytes = targetFormat.frameSizeBytes(PcmFrameChunker.DEFAULT_FRAME_DURATION_MS);
        int frameCount = Math.min(MAX_FRAMES, Math.max(MIN_FRAMES, trimmed.length() / 4));
        int totalBytes = frameCount * frameSizeBytes;
        int totalSamples = totalBytes / targetFormat.bytesPerSample();
        byte[] pcm = new byte[totalBytes];

        for (int sampleIdx = 0; sampleIdx < totalSamples; sampleIdx++) {
            double angle =
                    2.0 * Math.PI * TONE_FREQUENCY_HZ * sampleIdx / targetFormat.sampleRateHz();
            short sample = (short) Math.round(Math.sin(angle) * TONE_AMPLITUDE);
            int byteOffset = sampleIdx * 2;
            pcm[byteOffset] = (byte) (sample & 0xFF);
            pcm[byteOffset + 1] = (byte) ((sample >> 8) & 0xFF);
        }

        log.debug(
                "MockTtsAdapter synthesized deterministic PCM: callId={}, bytes={}, sampleRate={}",
                callId,
                pcm.length,
                targetFormat.sampleRateHz());
        return pcm;
    }
}
