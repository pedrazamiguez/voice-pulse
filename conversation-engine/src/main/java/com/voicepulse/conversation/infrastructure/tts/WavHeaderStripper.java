package com.voicepulse.conversation.infrastructure.tts;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Parses RIFF/WAVE audio payloads, skipping optional metadata chunks (such as {@code LIST} or
 * {@code fact}) and handling streaming WAV {@code 0xFFFFFFFF} data sizes to extract raw PCM audio
 * and format metadata.
 */
@Component
public class WavHeaderStripper {

    private static final int RIFF_HEADER_BYTES = 12;
    private static final int CHUNK_HEADER_BYTES = 8;
    private static final int FMT_MIN_CHUNK_BYTES = 16;
    private static final short PCM_AUDIO_FORMAT = 1;
    private static final int STREAMING_CHUNK_SIZE = -1;

    private static final String RIFF_ID = "RIFF";
    private static final String WAVE_ID = "WAVE";
    private static final String FMT_ID = "fmt ";
    private static final String DATA_ID = "data";

    /**
     * Checks whether {@code audioBytes} begins with a valid {@code RIFF...WAVE} container header.
     *
     * @param audioBytes raw audio bytes returned by a TTS provider
     * @return {@code true} if {@code audioBytes} is a RIFF/WAVE container
     */
    public boolean isWavContainer(byte[] audioBytes) {
        if (audioBytes == null || audioBytes.length < RIFF_HEADER_BYTES) {
            return false;
        }
        String riff = new String(audioBytes, 0, 4, StandardCharsets.US_ASCII);
        String wave = new String(audioBytes, 8, 4, StandardCharsets.US_ASCII);
        return RIFF_ID.equals(riff) && WAVE_ID.equals(wave);
    }

    /**
     * Strips the RIFF/WAVE container headers and extracts raw Linear PCM samples plus format
     * metadata.
     *
     * @param wavBytes complete or streaming RIFF/WAVE byte array
     * @return parsed PCM bytes and acoustic metadata
     */
    public ParsedWavAudio strip(byte[] wavBytes) {
        Objects.requireNonNull(wavBytes, "wavBytes cannot be null");
        if (!isWavContainer(wavBytes)) {
            throw new IllegalArgumentException("Payload is not a valid RIFF/WAVE container");
        }

        ByteBuffer buffer = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN);
        buffer.position(RIFF_HEADER_BYTES);

        boolean foundFmt = false;
        int sampleRateHz = 0;
        int channels = 0;
        int bitsPerSample = 0;

        while (buffer.remaining() >= CHUNK_HEADER_BYTES) {
            String chunkId = readChunkId(buffer);
            int chunkSize = buffer.getInt();

            if (FMT_ID.equals(chunkId)) {
                if (chunkSize < FMT_MIN_CHUNK_BYTES || chunkSize > buffer.remaining()) {
                    throw new IllegalArgumentException(
                            "Invalid WAV 'fmt ' chunk size: " + chunkSize);
                }
                short audioFormat = buffer.getShort();
                if (audioFormat != PCM_AUDIO_FORMAT) {
                    throw new IllegalArgumentException(
                            "Unsupported WAV audio format (expected PCM=1): " + audioFormat);
                }
                channels = Short.toUnsignedInt(buffer.getShort());
                sampleRateHz = buffer.getInt();
                buffer.getInt(); // byteRate
                buffer.getShort(); // blockAlign
                bitsPerSample = Short.toUnsignedInt(buffer.getShort());

                int extraFmtBytes = chunkSize - FMT_MIN_CHUNK_BYTES;
                skipBytesWithWordPadding(buffer, extraFmtBytes, chunkSize);
                foundFmt = true;
            } else if (DATA_ID.equals(chunkId)) {
                if (!foundFmt) {
                    throw new IllegalArgumentException(
                            "WAV 'data' chunk encountered before 'fmt ' chunk");
                }
                int available = buffer.remaining();
                int bytesToRead;
                if (chunkSize == STREAMING_CHUNK_SIZE
                        || Integer.toUnsignedLong(chunkSize) > available) {
                    bytesToRead = available;
                } else {
                    bytesToRead = chunkSize;
                }
                byte[] pcm = new byte[bytesToRead];
                buffer.get(pcm);
                return new ParsedWavAudio(pcm, sampleRateHz, channels, bitsPerSample);
            } else {
                if (chunkSize < 0 || chunkSize > buffer.remaining()) {
                    throw new IllegalArgumentException(
                            "Invalid WAV subchunk '" + chunkId + "' size: " + chunkSize);
                }
                skipBytesWithWordPadding(buffer, chunkSize, chunkSize);
            }
        }

        throw new IllegalArgumentException("WAV payload does not contain a 'data' chunk");
    }

    private static String readChunkId(ByteBuffer buffer) {
        byte[] idBytes = new byte[4];
        buffer.get(idBytes);
        return new String(idBytes, StandardCharsets.US_ASCII);
    }

    private static void skipBytesWithWordPadding(
            ByteBuffer buffer, int bytesToSkip, int declaredChunkSize) {
        if (bytesToSkip > 0) {
            buffer.position(buffer.position() + bytesToSkip);
        }
        if (declaredChunkSize % 2 != 0 && buffer.hasRemaining()) {
            buffer.get();
        }
    }
}
