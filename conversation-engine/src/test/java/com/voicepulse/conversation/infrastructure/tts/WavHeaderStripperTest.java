package com.voicepulse.conversation.infrastructure.tts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("WavHeaderStripper Unit Tests")
class WavHeaderStripperTest {

    private final WavHeaderStripper stripper = new WavHeaderStripper();

    @Test
    @DisplayName("Parses canonical 44-byte RIFF/WAVE container")
    void strip_canonical44ByteWav_extractsPcmAndFormat() {
        byte[] pcm = new byte[] {1, 2, 3, 4, 5, 6, 7, 8};
        byte[] wav = buildWav(16000, 1, 16, pcm, false, false);

        assertThat(stripper.isWavContainer(wav)).isTrue();
        ParsedWavAudio parsed = stripper.strip(wav);

        assertThat(parsed.pcmData()).isEqualTo(pcm);
        assertThat(parsed.sampleRateHz()).isEqualTo(16000);
        assertThat(parsed.channels()).isEqualTo(1);
        assertThat(parsed.bitsPerSample()).isEqualTo(16);
    }

    @Test
    @DisplayName("Skips extra LIST and fact metadata chunks with odd-length word padding")
    void strip_extraMetadataChunks_skipsAndExtractsData() {
        byte[] pcm = new byte[] {10, 20, 30, 40};
        byte[] wav = buildWav(24000, 2, 16, pcm, true, false);

        ParsedWavAudio parsed = stripper.strip(wav);

        assertThat(parsed.pcmData()).isEqualTo(pcm);
        assertThat(parsed.sampleRateHz()).isEqualTo(24000);
        assertThat(parsed.channels()).isEqualTo(2);
        assertThat(parsed.bitsPerSample()).isEqualTo(16);
    }

    @Test
    @DisplayName("Handles streaming WAV with 0xFFFFFFFF data chunk size")
    void strip_streamingWav_readsAvailableTrailingPcm() {
        byte[] pcm = new byte[] {9, 8, 7, 6, 5, 4};
        byte[] wav = buildWav(24000, 1, 16, pcm, false, true);

        ParsedWavAudio parsed = stripper.strip(wav);

        assertThat(parsed.pcmData()).isEqualTo(pcm);
        assertThat(parsed.sampleRateHz()).isEqualTo(24000);
    }

    @Test
    @DisplayName("Detects non-WAV raw PCM and rejects malformed containers")
    void isWavContainerAndInvalidContainers() {
        assertThat(stripper.isWavContainer(null)).isFalse();
        assertThat(stripper.isWavContainer(new byte[] {1, 2, 3})).isFalse();
        assertThat(stripper.isWavContainer(new byte[64])).isFalse();

        assertThatThrownBy(() -> stripper.strip(new byte[64]))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("RIFF/WAVE");
    }

    private static byte[] buildWav(
            int sampleRateHz,
            int channels,
            int bitsPerSample,
            byte[] pcmData,
            boolean includeMetadataChunks,
            boolean streamingSize) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] fmtPayload =
                ByteBuffer.allocate(16)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .putShort((short) 1)
                        .putShort((short) channels)
                        .putInt(sampleRateHz)
                        .putInt(sampleRateHz * channels * (bitsPerSample / 8))
                        .putShort((short) (channels * (bitsPerSample / 8)))
                        .putShort((short) bitsPerSample)
                        .array();

        ByteArrayOutputStream chunks = new ByteArrayOutputStream();
        writeChunk(chunks, "fmt ", fmtPayload.length, fmtPayload);
        if (includeMetadataChunks) {
            byte[] factPayload = new byte[] {0x04, 0x00, 0x00, 0x00};
            writeChunk(chunks, "fact", factPayload.length, factPayload);
            byte[] oddListPayload = new byte[] {'I', 'N', 'F', 'O', 'X'};
            writeChunk(chunks, "LIST", oddListPayload.length, oddListPayload);
            chunks.write(0); // RIFF word-alignment pad byte
        }
        int dataSizeHeader = streamingSize ? -1 : pcmData.length;
        writeChunk(chunks, "data", dataSizeHeader, pcmData);

        byte[] chunkBytes = chunks.toByteArray();
        ByteBuffer riffHeader = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
        riffHeader.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        riffHeader.putInt(streamingSize ? -1 : 4 + chunkBytes.length);
        riffHeader.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(riffHeader.array());
        out.writeBytes(chunkBytes);
        return out.toByteArray();
    }

    private static void writeChunk(
            ByteArrayOutputStream out, String id, int declaredSize, byte[] data) {
        ByteBuffer header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        header.put(id.getBytes(StandardCharsets.US_ASCII));
        header.putInt(declaredSize);
        out.writeBytes(header.array());
        out.writeBytes(data);
    }
}
