package com.voicepulse.loadgen.domain.service;

import com.voicepulse.loadgen.domain.model.AudioFrameSchedule;
import com.voicepulse.loadgen.domain.model.PcmFrameKind;
import com.voicepulse.loadgen.domain.model.SyntheticPcmFrame;
import com.voicepulse.loadgen.domain.ports.inbound.GenerateSyntheticAudioUseCase;
import com.voicepulse.shared.model.AudioFormat;
import java.util.Objects;

/**
 * Pure domain DSP synthesizer producing deterministic 16-bit little-endian Linear PCM frames.
 *
 * <p>Speech bursts use a 440 Hz tone calibrated to ~2,828 RMS (above the 500.0 VAD speech
 * threshold), while silence floors use a 60 Hz comfort tone calibrated to ~14 RMS (below the 100.0
 * VAD silence ceiling).
 */
public final class SyntheticPcmFrameGenerator implements GenerateSyntheticAudioUseCase {

    private static final double SPEECH_FREQUENCY_HZ = 440.0;
    private static final double SPEECH_AMPLITUDE = 4000.0;
    private static final double SILENCE_FREQUENCY_HZ = 60.0;
    private static final double SILENCE_AMPLITUDE = 20.0;

    @Override
    public SyntheticPcmFrame generateFrame(PcmFrameKind kind, AudioFormat format, int durationMs) {
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(format, "format must not be null");
        if (durationMs <= 0) {
            throw new IllegalArgumentException("durationMs must be positive: " + durationMs);
        }

        int byteLength = format.frameSizeBytes(durationMs);
        int sampleCount = byteLength / format.bytesPerSample();
        byte[] pcm = new byte[byteLength];

        double frequency =
                kind == PcmFrameKind.SPEECH_BURST ? SPEECH_FREQUENCY_HZ : SILENCE_FREQUENCY_HZ;
        double amplitude = kind == PcmFrameKind.SPEECH_BURST ? SPEECH_AMPLITUDE : SILENCE_AMPLITUDE;

        for (int i = 0; i < sampleCount; i++) {
            double angle = 2.0 * Math.PI * frequency * i / format.sampleRateHz();
            short sample = (short) Math.round(amplitude * Math.sin(angle));
            int byteOffset = i * 2;
            pcm[byteOffset] = (byte) (sample & 0xFF);
            pcm[byteOffset + 1] = (byte) ((sample >>> 8) & 0xFF);
        }

        return new SyntheticPcmFrame(kind, format, durationMs, pcm);
    }

    @Override
    public PcmFrameKind selectFrameKind(long sequenceNumber, AudioFrameSchedule schedule) {
        if (sequenceNumber < 0L) {
            throw new IllegalArgumentException(
                    "sequenceNumber must be non-negative: " + sequenceNumber);
        }
        Objects.requireNonNull(schedule, "schedule must not be null");
        long cyclePosition = sequenceNumber % schedule.cycleLength();
        return cyclePosition < schedule.speechBurstFrames()
                ? PcmFrameKind.SPEECH_BURST
                : PcmFrameKind.SILENCE_FLOOR;
    }
}
