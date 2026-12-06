package com.voicepulse.shared.infrastructure.kafka.serializer;

import static com.voicepulse.shared.infrastructure.kafka.serializer.OutboundAudioChunkEnvelopeSerializer.ENVELOPE_TYPE_OUTBOUND;
import static com.voicepulse.shared.infrastructure.kafka.serializer.OutboundAudioChunkEnvelopeSerializer.FLAG_FINAL_CHUNK;
import static com.voicepulse.shared.infrastructure.kafka.serializer.OutboundAudioChunkEnvelopeSerializer.HEADER_SIZE;
import static com.voicepulse.shared.infrastructure.kafka.serializer.OutboundAudioChunkEnvelopeSerializer.MAGIC_BYTE;
import static com.voicepulse.shared.infrastructure.kafka.serializer.OutboundAudioChunkEnvelopeSerializer.VERSION_1;

import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import com.voicepulse.shared.model.CallId;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.serialization.Deserializer;

/**
 * High-performance binary Kafka {@link Deserializer} for {@link OutboundAudioChunkEnvelope}.
 *
 * <p>Parses incoming byte payloads according to the VoicePulse 48-byte outbound framing protocol
 * with strict header, flag, alignment, and boundary checks against malformed or truncated frames.
 */
public class OutboundAudioChunkEnvelopeDeserializer
        implements Deserializer<OutboundAudioChunkEnvelope> {

    @Override
    public void configure(Map<String, ?> configs, boolean isKey) {
        // No custom configuration required
    }

    @Override
    public OutboundAudioChunkEnvelope deserialize(String topic, byte[] data) {
        if (data == null || data.length == 0) {
            return null;
        }

        if (data.length < HEADER_SIZE) {
            throw new SerializationException(
                    "Payload length "
                            + data.length
                            + " is less than minimum header size "
                            + HEADER_SIZE);
        }

        ByteBuffer buffer = ByteBuffer.wrap(data);

        byte magic = buffer.get();
        if (magic != MAGIC_BYTE) {
            throw new SerializationException(
                    String.format(
                            "Invalid magic byte: 0x%02X, expected 0x%02X", magic, MAGIC_BYTE));
        }

        byte envelopeType = buffer.get();
        if (envelopeType != ENVELOPE_TYPE_OUTBOUND) {
            throw new SerializationException(
                    String.format(
                            "Invalid envelope type: 0x%02X, expected 0x%02X",
                            envelopeType, ENVELOPE_TYPE_OUTBOUND));
        }

        byte version = buffer.get();
        if (version != VERSION_1) {
            throw new SerializationException("Unsupported binary protocol version: " + version);
        }

        long msb = buffer.getLong();
        long lsb = buffer.getLong();
        CallId callId = new CallId(new UUID(msb, lsb));

        long turnId = buffer.getLong();
        if (turnId < 0) {
            throw new SerializationException("Invalid negative turnId: " + turnId);
        }

        long sequenceNumber = buffer.getLong();
        if (sequenceNumber < 0) {
            throw new SerializationException("Invalid negative sequenceNumber: " + sequenceNumber);
        }

        long epochMs = buffer.getLong();
        Instant timestamp = Instant.ofEpochMilli(epochMs);

        byte flags = buffer.get();
        if ((flags & ~FLAG_FINAL_CHUNK) != 0) {
            throw new SerializationException(
                    String.format("Invalid outbound flags byte: 0x%02X", flags));
        }
        boolean isFinalChunk = (flags & FLAG_FINAL_CHUNK) != 0;

        int pcmLength = buffer.getInt();
        if (pcmLength < 0 || pcmLength > OutboundAudioChunkEnvelope.MAX_PAYLOAD_SIZE_BYTES) {
            throw new SerializationException("Invalid PCM payload length: " + pcmLength);
        }
        if (!isFinalChunk && pcmLength == 0) {
            throw new SerializationException(
                    "Empty PCM payload is only allowed when isFinalChunk is true");
        }
        if (pcmLength % 2 != 0) {
            throw new SerializationException(
                    "Invalid unaligned 16-bit PCM payload length: " + pcmLength);
        }

        if (buffer.remaining() < pcmLength) {
            throw new SerializationException(
                    "Buffer underflow: remaining "
                            + buffer.remaining()
                            + " < expected "
                            + pcmLength);
        }

        byte[] pcmData = new byte[pcmLength];
        buffer.get(pcmData);

        return new OutboundAudioChunkEnvelope(
                callId, turnId, sequenceNumber, timestamp, pcmData, isFinalChunk);
    }

    @Override
    public void close() {
        // Stateless, no resources to release
    }
}
