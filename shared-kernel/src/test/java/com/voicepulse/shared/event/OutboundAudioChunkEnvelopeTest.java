package com.voicepulse.shared.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.instancio.Select.field;

import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import org.instancio.Instancio;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("OutboundAudioChunkEnvelope Domain Model Tests")
class OutboundAudioChunkEnvelopeTest {

    private static final CallId CALL_ID = CallId.generate();
    private static final Instant NOW = Instant.parse("2026-12-06T08:00:00Z");
    private static final byte[] VALID_PCM = new byte[640];

    @Test
    @DisplayName("Should successfully construct an OutboundAudioChunkEnvelope with valid fields")
    void shouldConstructValidEnvelope() {
        OutboundAudioChunkEnvelope envelope =
                Instancio.of(OutboundAudioChunkEnvelope.class)
                        .set(field(OutboundAudioChunkEnvelope::callId), CALL_ID)
                        .set(field(OutboundAudioChunkEnvelope::turnId), 1L)
                        .set(field(OutboundAudioChunkEnvelope::sequenceNumber), 0L)
                        .set(field(OutboundAudioChunkEnvelope::timestamp), NOW)
                        .set(field(OutboundAudioChunkEnvelope::pcmData), VALID_PCM)
                        .set(field(OutboundAudioChunkEnvelope::isFinalChunk), false)
                        .create();

        assertThat(envelope.callId()).isEqualTo(CALL_ID);
        assertThat(envelope.turnId()).isEqualTo(1L);
        assertThat(envelope.sequenceNumber()).isZero();
        assertThat(envelope.timestamp()).isEqualTo(NOW);
        assertThat(envelope.pcmData()).isEqualTo(VALID_PCM);
        assertThat(envelope.isFinalChunk()).isFalse();
    }

    @Test
    @DisplayName("Should allow zero-byte final sentinel chunk when isFinalChunk is true")
    void shouldAllowZeroByteFinalSentinel() {
        OutboundAudioChunkEnvelope sentinel =
                new OutboundAudioChunkEnvelope(CALL_ID, 2L, 10L, NOW, new byte[0], true);

        assertThat(sentinel.isFinalChunk()).isTrue();
        assertThat(sentinel.pcmData()).isEmpty();
    }

    @Test
    @DisplayName("Should enforce null checks on mandatory components")
    void shouldRejectNullComponents() {
        assertThatThrownBy(
                        () -> new OutboundAudioChunkEnvelope(null, 0L, 0L, NOW, VALID_PCM, false))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("callId");

        assertThatThrownBy(
                        () ->
                                new OutboundAudioChunkEnvelope(
                                        CALL_ID, 0L, 0L, null, VALID_PCM, false))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("timestamp");

        assertThatThrownBy(() -> new OutboundAudioChunkEnvelope(CALL_ID, 0L, 0L, NOW, null, false))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("pcmData");
    }

    @Test
    @DisplayName("Should reject negative turnId and negative sequenceNumber")
    void shouldRejectNegativeTurnOrSequence() {
        assertThatThrownBy(
                        () ->
                                new OutboundAudioChunkEnvelope(
                                        CALL_ID, -1L, 0L, NOW, VALID_PCM, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("turnId cannot be negative");

        assertThatThrownBy(
                        () ->
                                new OutboundAudioChunkEnvelope(
                                        CALL_ID, 0L, -1L, NOW, VALID_PCM, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sequenceNumber cannot be negative");
    }

    @Test
    @DisplayName("Should reject empty pcmData when isFinalChunk is false")
    void shouldRejectEmptyNonFinalPcmData() {
        assertThatThrownBy(
                        () ->
                                new OutboundAudioChunkEnvelope(
                                        CALL_ID, 0L, 0L, NOW, new byte[0], false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("pcmData cannot be empty");
    }

    @Test
    @DisplayName("Should reject pcmData exceeding 64 KB DoS limit")
    void shouldRejectOversizedPcmData() {
        byte[] oversized = new byte[OutboundAudioChunkEnvelope.MAX_PAYLOAD_SIZE_BYTES + 2];
        assertThatThrownBy(
                        () ->
                                new OutboundAudioChunkEnvelope(
                                        CALL_ID, 0L, 0L, NOW, oversized, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exceeds 64 KB DoS limit");
    }

    @Test
    @DisplayName("Should reject non-16-bit-aligned pcmData")
    void shouldRejectUnalignedPcmData() {
        byte[] unaligned = new byte[3];
        assertThatThrownBy(
                        () ->
                                new OutboundAudioChunkEnvelope(
                                        CALL_ID, 0L, 0L, NOW, unaligned, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not 16-bit PCM sample-aligned");
    }

    @Test
    @DisplayName("Should enforce defensive array copying on construction and accessor")
    void shouldDefensivelyCopyPcmData() {
        byte[] original = new byte[] {0x10, 0x20};
        OutboundAudioChunkEnvelope envelope =
                new OutboundAudioChunkEnvelope(CALL_ID, 1L, 2L, NOW, original, false);

        original[0] = (byte) 0xFF;
        assertThat(envelope.pcmData()[0]).isEqualTo((byte) 0x10);

        byte[] fromGetter = envelope.pcmData();
        fromGetter[0] = (byte) 0xEE;
        assertThat(envelope.pcmData()[0]).isEqualTo((byte) 0x10);
    }

    @Test
    @DisplayName("Should implement value-based equals, hashCode, and concise toString")
    void shouldImplementValueEqualityAndToString() {
        byte[] pcm1 = new byte[] {0x01, 0x02};
        byte[] pcm2 = new byte[] {0x01, 0x02};
        byte[] pcm3 = new byte[] {0x03, 0x04};

        OutboundAudioChunkEnvelope env1 =
                new OutboundAudioChunkEnvelope(CALL_ID, 3L, 5L, NOW, pcm1, false);
        OutboundAudioChunkEnvelope env2 =
                new OutboundAudioChunkEnvelope(CALL_ID, 3L, 5L, NOW, pcm2, false);
        OutboundAudioChunkEnvelope env3 =
                new OutboundAudioChunkEnvelope(CALL_ID, 3L, 5L, NOW, pcm3, false);
        OutboundAudioChunkEnvelope env4 =
                new OutboundAudioChunkEnvelope(CALL_ID, 3L, 5L, NOW, pcm1, true);

        assertThat(env1).isEqualTo(env2);
        assertThat(env1.hashCode()).isEqualTo(env2.hashCode());
        assertThat(env1).isNotEqualTo(env3);
        assertThat(env1).isNotEqualTo(env4);
        assertThat(env1).isNotEqualTo(null);

        String str = env1.toString();
        assertThat(str)
                .contains("OutboundAudioChunkEnvelope")
                .contains(CALL_ID.toString())
                .contains("turnId=3")
                .contains("pcmBytes=2")
                .contains("isFinalChunk=false");
    }
}
