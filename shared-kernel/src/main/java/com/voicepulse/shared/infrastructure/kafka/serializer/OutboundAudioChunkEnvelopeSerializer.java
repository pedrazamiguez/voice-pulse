package com.voicepulse.shared.infrastructure.kafka.serializer;

import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import java.nio.ByteBuffer;
import java.util.Map;
import org.apache.kafka.common.serialization.Serializer;

/**
 * High-performance, zero-allocation binary Kafka {@link Serializer} for {@link
 * OutboundAudioChunkEnvelope}.
 *
 * <p>Encodes outbound TTS audio chunks into a compact 48-byte binary header followed by raw 16-bit
 * PCM sample bytes, avoiding intermediate streams and unnecessary memory allocations.
 */
public class OutboundAudioChunkEnvelopeSerializer
        implements Serializer<OutboundAudioChunkEnvelope> {

    /** Magic identifier byte ('V' in ASCII). */
    public static final byte MAGIC_BYTE = 0x56;

    /** Envelope type byte identifying outbound audio frames ('O' in ASCII). */
    public static final byte ENVELOPE_TYPE_OUTBOUND = 0x4F;

    /** Binary protocol version 1. */
    public static final byte VERSION_1 = 0x01;

    /** Bitmask flag indicating the final chunk of an outbound turn. */
    public static final byte FLAG_FINAL_CHUNK = 0x01;

    /** Fixed binary framing header size in bytes. */
    public static final int HEADER_SIZE = 48;

    @Override
    public void configure(Map<String, ?> configs, boolean isKey) {
        // No custom configuration required
    }

    @Override
    public byte[] serialize(String topic, OutboundAudioChunkEnvelope data) {
        if (data == null) {
            return null;
        }

        byte[] pcmData = data.pcmData();
        byte[] result = new byte[HEADER_SIZE + pcmData.length];
        ByteBuffer buffer = ByteBuffer.wrap(result);

        buffer.put(MAGIC_BYTE);
        buffer.put(ENVELOPE_TYPE_OUTBOUND);
        buffer.put(VERSION_1);
        buffer.putLong(data.callId().value().getMostSignificantBits());
        buffer.putLong(data.callId().value().getLeastSignificantBits());
        buffer.putLong(data.turnId());
        buffer.putLong(data.sequenceNumber());
        buffer.putLong(data.timestamp().toEpochMilli());
        buffer.put(data.isFinalChunk() ? FLAG_FINAL_CHUNK : (byte) 0x00);
        buffer.putInt(pcmData.length);
        buffer.put(pcmData);

        return result;
    }

    @Override
    public void close() {
        // Stateless, no resources to release
    }
}
