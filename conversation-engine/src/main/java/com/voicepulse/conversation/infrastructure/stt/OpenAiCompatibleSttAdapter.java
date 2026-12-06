package com.voicepulse.conversation.infrastructure.stt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voicepulse.conversation.domain.ports.outbound.SpeechToTextPort;
import com.voicepulse.conversation.infrastructure.stt.config.SttClientProperties;
import com.voicepulse.conversation.infrastructure.stt.dto.SttTranscriptionResponseDto;
import com.voicepulse.shared.infrastructure.tracing.HttpClientTracingSupport;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Objects;
import java.util.Optional;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Live Speech-to-Text adapter implementing {@link SpeechToTextPort} against OpenAI-compatible
 * {@code /v1/audio/transcriptions} endpoints (e.g., faster-whisper, Speaches, OpenAI).
 *
 * <p>Operates fail-open on timeouts, non-2xx HTTP responses, or malformed JSON so transient STT
 * outages never crash active telephony pipelines.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "voicepulse.conversation.stt", name = "mode", havingValue = "live")
public class OpenAiCompatibleSttAdapter implements SpeechToTextPort {

    private final @NonNull HttpClient sttHttpClient;
    private final @NonNull ObjectMapper objectMapper;
    private final @NonNull SttClientProperties properties;
    private final @NonNull PcmToWavEncoder pcmToWavEncoder;
    private final @NonNull MultipartFormBodyBuilder multipartFormBodyBuilder;
    private final @NonNull HttpClientTracingSupport tracingSupport;

    @Override
    public Optional<String> transcribe(CallId callId, byte[] pcmAudio, AudioFormat format) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(pcmAudio, "pcmAudio cannot be null");
        Objects.requireNonNull(format, "format cannot be null");

        if (pcmAudio.length == 0) {
            return Optional.empty();
        }

        URI endpoint = URI.create(properties.endpointUrl());
        try {
            byte[] wavBytes = pcmToWavEncoder.encode(pcmAudio, format);
            MultipartPayload payload =
                    multipartFormBodyBuilder.buildTranscriptionRequest(
                            wavBytes, properties.model(), properties.language());

            HttpRequest.Builder requestBuilder =
                    HttpRequest.newBuilder(endpoint)
                            .timeout(properties.timeout())
                            .header("Content-Type", payload.contentType())
                            .header("Accept", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofByteArray(payload.body()));

            if (!properties.apiKey().isBlank()) {
                requestBuilder.header("Authorization", "Bearer " + properties.apiKey());
            }
            tracingSupport.injectTraceHeaders(requestBuilder);

            HttpRequest request = requestBuilder.build();
            HttpResponse<String> response =
                    tracingSupport.executeObserved(
                            "stt.audio.transcriptions",
                            "POST",
                            endpoint.toString(),
                            () -> sendHttpRequest(request));

            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                log.warn(
                        "STT endpoint returned non-success status: callId={}, status={}, uri={}",
                        callId,
                        status,
                        endpoint);
                return Optional.empty();
            }

            SttTranscriptionResponseDto dto =
                    objectMapper.readValue(response.body(), SttTranscriptionResponseDto.class);
            if (dto == null || dto.text() == null || dto.text().isBlank()) {
                return Optional.empty();
            }
            return Optional.of(dto.text().trim());
        } catch (IOException | UncheckedIOException | IllegalArgumentException ex) {
            log.warn(
                    "STT transcription failed (fail-open): callId={}, uri={}, error={}",
                    callId,
                    endpoint,
                    ex.getMessage());
            return Optional.empty();
        } catch (RuntimeException ex) {
            log.warn("Unexpected STT failure (fail-open): callId={}, uri={}", callId, endpoint, ex);
            return Optional.empty();
        }
    }

    private HttpResponse<String> sendHttpRequest(HttpRequest request) {
        try {
            return sttHttpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while awaiting STT response", ex);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
