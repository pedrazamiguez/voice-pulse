package com.voicepulse.shared.infrastructure.kafka.serializer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.instancio.Select.field;

import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import java.util.Arrays;
import org.apache.kafka.common.errors.SerializationException;
import org.instancio.Instancio;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("OutboundAudioChunkEnvelope Binary Kafka Serialization Tests")
class OutboundAudioChunkEnvelopeSerializationTest {

    private static final String TOPIC = "telephony.calls.outbound";
    private static final CallId CALL_ID = CallId.generate();
    private static final Instant NOW = Instant.ofEpochMilli(1731146400000L);

    private OutboundAudioChunkEnvelopeSerializer serializer;
    private OutboundAudioChunkEnvelopeDeserializer deserializer;

    @BeforeEach
    void setUp() {
        serializer = new OutboundAudioChunkEnvelopeSerializer();
        deserializer = new OutboundAudioChunkEnvelopeDeserializer();
    }

    @AfterEach
    void tearDown() {
        serializer.close();
        deserializer.close();
    }

    @Test
    @DisplayName(
            "Should serialize and deserialize normal OutboundAudioChunkEnvelope with 100%"
                    + " round-trip fidelity")
    void shouldSerializeAndDeserializeNormalFrame() {
        byte[] pcmData = new byte[640];
        Arrays.fill(pcmData, (byte) 0x2A);

        OutboundAudioChunkEnvelope original =
                Instancio.of(OutboundAudioChunkEnvelope.class)
                        .set(field(OutboundAudioChunkEnvelope::callId), CALL_ID)
                        .set(field(OutboundAudioChunkEnvelope::turnId), 7L)
                        .set(field(OutboundAudioChunkEnvelope::sequenceNumber), 123L)
                        .set(field(OutboundAudioChunkEnvelope::timestamp), NOW)
                        .set(field(OutboundAudioChunkEnvelope::pcmData), pcmData)
                        .set(field(OutboundAudioChunkEnvelope::isFinalChunk), false)
                        .create();

        byte[] serialized = serializer.serialize(TOPIC, original);
        assertThat(serialized).isNotNull();
        assertThat(serialized.length)
                .isEqualTo(OutboundAudioChunkEnvelopeSerializer.HEADER_SIZE + pcmData.length);

        OutboundAudioChunkEnvelope deserialized = deserializer.deserialize(TOPIC, serialized);
        assertThat(deserialized).isEqualTo(original);
    }

    @Test
    @DisplayName(
            "Should serialize and deserialize zero-byte final sentinel OutboundAudioChunkEnvelope")
    void shouldSerializeAndDeserializeFinalSentinel() {
        OutboundAudioChunkEnvelope sentinel =
                new OutboundAudioChunkEnvelope(CALL_ID, 4L, 99L, NOW, new byte[0], true);

        byte[] serialized = serializer.serialize(TOPIC, sentinel);
        assertThat(serialized).hasSize(OutboundAudioChunkEnvelopeSerializer.HEADER_SIZE);

        OutboundAudioChunkEnvelope deserialized = deserializer.deserialize(TOPIC, serialized);
        assertThat(deserialized).isEqualTo(sentinel);
        assertThat(deserialized.isFinalChunk()).isTrue();
        assertThat(deserialized.pcmData()).isEmpty();
    }

    @Test
    @DisplayName("Should return null when serializing or deserializing null/empty data")
    void shouldHandleNullAndEmpty() {
        assertThat(serializer.serialize(TOPIC, null)).isNull();
        assertThat(deserializer.deserialize(TOPIC, null)).isNull();
        assertThat(deserializer.deserialize(TOPIC, new byte[0])).isNull();
    }

    @Test
    @DisplayName("Should reject data shorter than minimum 48-byte header size")
    void shouldRejectTruncatedHeader() {
        byte[] shortData = new byte[OutboundAudioChunkEnvelopeSerializer.HEADER_SIZE - 1];

        assertThatThrownBy(() -> deserializer.deserialize(TOPIC, shortData))
                .isInstanceOf(SerializationException.class)
                .hasMessageContaining("less than minimum header size");
    }

    @Test
    @DisplayName("Should reject payload with invalid magic byte")
    void shouldRejectInvalidMagicByte() {
        byte[] serialized = serializeSample(false);
        serialized[0] = (byte) 0x00;

        assertThatThrownBy(() -> deserializer.deserialize(TOPIC, serialized))
                .isInstanceOf(SerializationException.class)
                .hasMessageContaining("Invalid magic byte");
    }

    @Test
    @DisplayName("Should reject payload with invalid envelope type byte")
    void shouldRejectInvalidEnvelopeType() {
        byte[] serialized = serializeSample(false);
        serialized[1] = (byte) 0x49;

        assertThatThrownBy(() -> deserializer.deserialize(TOPIC, serialized))
                .isInstanceOf(SerializationException.class)
                .hasMessageContaining("Invalid envelope type");
    }

    @Test
    @DisplayName("Should reject payload with unsupported protocol version")
    void shouldRejectUnsupportedVersion() {
        byte[] serialized = serializeSample(false);
        serialized[2] = (byte) 0x99;

        assertThatThrownBy(() -> deserializer.deserialize(TOPIC, serialized))
                .isInstanceOf(SerializationException.class)
                .hasMessageContaining("Unsupported binary protocol version");
    }

    @Test
    @DisplayName("Should reject payload with corrupted flags byte")
    void shouldRejectCorruptedFlags() {
        byte[] serialized = serializeSample(false);
        // Flags byte offset: magic(1) + type(1) + version(1) + uuid(16) + turnId(8) + seq(8) +
        // ts(8) = 43
        serialized[43] = (byte) 0x80;

        assertThatThrownBy(() -> deserializer.deserialize(TOPIC, serialized))
                .isInstanceOf(SerializationException.class)
                .hasMessageContaining("Invalid outbound flags byte");
    }

    @Test
    @DisplayName("Should reject payload when buffer is truncated before specified pcmLength")
    void shouldRejectTruncatedPayload() {
        byte[] serialized = serializeSample(false);
        byte[] truncated = Arrays.copyOf(serialized, serialized.length - 10);

        assertThatThrownBy(() -> deserializer.deserialize(TOPIC, truncated))
                .isInstanceOf(SerializationException.class)
                .hasMessageContaining("Buffer underflow");
    }

    @Test
    @DisplayName("Should benchmark 10,000 serialize/deserialize iterations under 200 ms")
    void benchmarkHighThroughputSerialization() {
        OutboundAudioChunkEnvelope envelope =
                new OutboundAudioChunkEnvelope(CALL_ID, 2L, 999L, NOW, new byte[640], false);

        long start = System.nanoTime();
        for (int i = 0; i < 10000; i++) {
            byte[] bytes = serializer.serialize(TOPIC, envelope);
            OutboundAudioChunkEnvelope result = deserializer.deserialize(TOPIC, bytes);
            assertThat(result.sequenceNumber()).isEqualTo(999L);
        }
        long durationMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(durationMs).isLessThan(200);
    }

    private byte[] serializeSample(boolean isFinalChunk) {
        OutboundAudioChunkEnvelope envelope =
                new OutboundAudioChunkEnvelope(CALL_ID, 1L, 1L, NOW, new byte[640], isFinalChunk);
        return serializer.serialize(TOPIC, envelope);
    }
}
