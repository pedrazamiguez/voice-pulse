package com.voicepulse.shared.event;

import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable domain record representing a synthesized outbound bot audio chunk streamed from {@code
 * conversation-engine} to {@code edge-gateway-service} over {@code telephony.calls.outbound}.
 *
 * <p>Enforces 16-bit PCM sample alignment, DoS size boundaries, non-empty payload invariants
 * (except zero-byte final turn sentinels), and defensive array cloning.
 */
public record OutboundAudioChunkEnvelope(
        CallId callId,
        long turnId,
        long sequenceNumber,
        Instant timestamp,
        byte[] pcmData,
        boolean isFinalChunk) {

    /** Maximum permissible raw PCM payload size in bytes (64 KB DoS defense boundary). */
    public static final int MAX_PAYLOAD_SIZE_BYTES = 65536;

    public OutboundAudioChunkEnvelope {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(timestamp, "timestamp cannot be null");
        Objects.requireNonNull(pcmData, "pcmData cannot be null");

        if (turnId < 0) {
            throw new IllegalArgumentException("turnId cannot be negative: " + turnId);
        }
        if (sequenceNumber < 0) {
            throw new IllegalArgumentException(
                    "sequenceNumber cannot be negative: " + sequenceNumber);
        }
        if (pcmData.length > MAX_PAYLOAD_SIZE_BYTES) {
            throw new IllegalArgumentException(
                    "pcmData exceeds 64 KB DoS limit: " + pcmData.length);
        }
        if (!isFinalChunk && pcmData.length == 0) {
            throw new IllegalArgumentException(
                    "pcmData cannot be empty when isFinalChunk is false");
        }
        if (pcmData.length % 2 != 0) {
            throw new IllegalArgumentException(
                    "pcmData is not 16-bit PCM sample-aligned: length " + pcmData.length);
        }

        pcmData = pcmData.clone();
    }

    @Override
    public byte[] pcmData() {
        return pcmData.clone();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof OutboundAudioChunkEnvelope that)) {
            return false;
        }
        return turnId == that.turnId
                && sequenceNumber == that.sequenceNumber
                && isFinalChunk == that.isFinalChunk
                && Objects.equals(callId, that.callId)
                && Objects.equals(timestamp, that.timestamp)
                && Arrays.equals(pcmData, that.pcmData);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(callId, turnId, sequenceNumber, timestamp, isFinalChunk);
        result = 31 * result + Arrays.hashCode(pcmData);
        return result;
    }

    @Override
    public String toString() {
        return "OutboundAudioChunkEnvelope[callId="
                + callId
                + ", turnId="
                + turnId
                + ", sequenceNumber="
                + sequenceNumber
                + ", timestamp="
                + timestamp
                + ", pcmBytes="
                + pcmData.length
                + ", isFinalChunk="
                + isFinalChunk
                + "]";
    }
}
