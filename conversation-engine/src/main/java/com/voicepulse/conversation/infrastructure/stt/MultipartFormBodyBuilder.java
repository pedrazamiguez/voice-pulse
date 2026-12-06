package com.voicepulse.conversation.infrastructure.stt;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Builds RFC 7578 {@code multipart/form-data} request bodies for OpenAI-compatible {@code
 * /v1/audio/transcriptions} endpoints.
 */
@Component
public class MultipartFormBodyBuilder {

    private static final String CRLF = "\r\n";
    private static final String RESPONSE_FORMAT_JSON = "json";

    /**
     * Serializes a WAV audio file and STT parameters into a {@code multipart/form-data} payload.
     *
     * @param wavAudio encoded RIFF/WAVE bytes
     * @param model target transcription model name
     * @param language ISO-639-1 language code
     * @return serialized {@link MultipartPayload} with matching boundary content-type
     */
    public MultipartPayload buildTranscriptionRequest(
            byte[] wavAudio, String model, String language) {
        Objects.requireNonNull(wavAudio, "wavAudio cannot be null");
        if (wavAudio.length == 0) {
            throw new IllegalArgumentException("wavAudio must be non-empty");
        }
        String validatedModel = validateHeaderSafeValue("model", model);
        String validatedLanguage = validateHeaderSafeValue("language", language);

        String boundary =
                "----VoicePulseSttBoundary" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream out = new ByteArrayOutputStream(wavAudio.length + 512);

        writeBoundaryStart(out, boundary);
        writeAscii(
                out,
                "Content-Disposition: form-data; name=\"file\"; filename=\"utterance.wav\"" + CRLF);
        writeAscii(out, "Content-Type: audio/wav" + CRLF + CRLF);
        out.writeBytes(wavAudio);
        writeAscii(out, CRLF);

        writeFormField(out, boundary, "model", validatedModel);
        writeFormField(out, boundary, "language", validatedLanguage);
        writeFormField(out, boundary, "response_format", RESPONSE_FORMAT_JSON);

        writeAscii(out, "--" + boundary + "--" + CRLF);

        return new MultipartPayload("multipart/form-data; boundary=" + boundary, out.toByteArray());
    }

    private static void writeFormField(
            ByteArrayOutputStream out, String boundary, String name, String value) {
        writeBoundaryStart(out, boundary);
        writeAscii(out, "Content-Disposition: form-data; name=\"" + name + "\"" + CRLF + CRLF);
        writeUtf8(out, value);
        writeAscii(out, CRLF);
    }

    private static void writeBoundaryStart(ByteArrayOutputStream out, String boundary) {
        writeAscii(out, "--" + boundary + CRLF);
    }

    private static void writeAscii(ByteArrayOutputStream out, String value) {
        out.writeBytes(value.getBytes(StandardCharsets.US_ASCII));
    }

    private static void writeUtf8(ByteArrayOutputStream out, String value) {
        out.writeBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String validateHeaderSafeValue(String fieldName, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        String trimmed = value.trim();
        if (trimmed.indexOf('\r') >= 0 || trimmed.indexOf('\n') >= 0) {
            throw new IllegalArgumentException(fieldName + " must not contain CR or LF characters");
        }
        return trimmed;
    }
}
