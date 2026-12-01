package com.voicepulse.loadgen.domain.ports.inbound;

import com.voicepulse.loadgen.domain.model.AudioFrameSchedule;
import com.voicepulse.loadgen.domain.model.PcmFrameKind;
import com.voicepulse.loadgen.domain.model.SyntheticPcmFrame;
import com.voicepulse.shared.model.AudioFormat;

/** Driving port for synthesizing deterministic PCM audio frames and cadence selection. */
public interface GenerateSyntheticAudioUseCase {

    /**
     * Generates a deterministic 16-bit little-endian PCM frame of the requested kind and length.
     */
    SyntheticPcmFrame generateFrame(PcmFrameKind kind, AudioFormat format, int durationMs);

    /** Selects speech or silence for a given zero-based frame sequence number. */
    PcmFrameKind selectFrameKind(long sequenceNumber, AudioFrameSchedule schedule);
}
