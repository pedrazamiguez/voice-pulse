package com.voicepulse.conversation.infrastructure.stt;

import com.voicepulse.shared.model.AudioEncoding;
import com.voicepulse.shared.model.AudioFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Encodes raw signed 16-bit Little-Endian Linear PCM audio bytes into a canonical 44-byte RIFF/WAVE
 * container payload.
 */
@Component
public class PcmToWavEncoder {

    private static final int WAV_HEADER_BYTES = 44;
    private static final int RIFF_CHUNK_OVERHEAD = 36;
    private static final int PCM_SUBCHUNK1_SIZE = 16;
    private static final short PCM_AUDIO_FORMAT = 1;

    private static final byte[] RIFF_TAG = "RIFF".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] WAVE_TAG = "WAVE".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] FMT_TAG = "fmt ".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] DATA_TAG = "data".getBytes(StandardCharsets.US_ASCII);

    /**
     * Wraps raw Linear PCM samples with a canonical 44-byte RIFF/WAVE header.
     *
     * @param pcmData raw signed 16-bit LE PCM byte array
     * @param format acoustic format describing {@code pcmData}
     * @return complete WAV file byte array
     */
    public byte[] encode(byte[] pcmData, AudioFormat format) {
        Objects.requireNonNull(pcmData, "pcmData cannot be null");
        Objects.requireNonNull(format, "format cannot be null");

        if (pcmData.length == 0) {
            throw new IllegalArgumentException("pcmData must be non-empty");
        }
        if (format.encoding() != AudioEncoding.LINEAR_PCM) {
            throw new IllegalArgumentException(
                    "Unsupported audio encoding for WAV: " + format.encoding());
        }
        if (pcmData.length % format.bytesPerSample() != 0) {
            throw new IllegalArgumentException(
                    "pcmData is not sample-aligned: length "
                            + pcmData.length
                            + " not divisible by "
                            + format.bytesPerSample());
        }
        if (pcmData.length > Integer.MAX_VALUE - WAV_HEADER_BYTES) {
            throw new IllegalArgumentException(
                    "pcmData exceeds maximum WAV frame size: " + pcmData.length);
        }

        ByteBuffer buffer =
                ByteBuffer.allocate(WAV_HEADER_BYTES + pcmData.length)
                        .order(ByteOrder.LITTLE_ENDIAN);

        buffer.put(RIFF_TAG);
        buffer.putInt(RIFF_CHUNK_OVERHEAD + pcmData.length);
        buffer.put(WAVE_TAG);
        buffer.put(FMT_TAG);
        buffer.putInt(PCM_SUBCHUNK1_SIZE);
        buffer.putShort(PCM_AUDIO_FORMAT);
        buffer.putShort((short) format.channels());
        buffer.putInt(format.sampleRateHz());
        buffer.putInt(format.bytesPerSecond());
        buffer.putShort((short) format.bytesPerSample());
        buffer.putShort((short) format.bitDepth());
        buffer.put(DATA_TAG);
        buffer.putInt(pcmData.length);
        buffer.put(pcmData);

        return buffer.array();
    }
}
