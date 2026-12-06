package com.voicepulse.conversation.infrastructure.tts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voicepulse.conversation.domain.ports.outbound.TextToSpeechPort;
import com.voicepulse.conversation.infrastructure.tts.config.TtsClientProperties;
import com.voicepulse.conversation.infrastructure.tts.dto.TtsSpeechRequestDto;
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
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Live Text-to-Speech adapter implementing {@link TextToSpeechPort} against OpenAI-compatible
 * {@code /v1/audio/speech} endpoints (e.g., Kokoro-FastAPI, Piper, OpenAI).
 *
 * <p>Operates fail-open on timeouts, non-2xx HTTP responses, or malformed payloads, and honors
 * Virtual Thread interruption cleanly on barge-in cancellation.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "voicepulse.conversation.tts", name = "mode", havingValue = "live")
public class OpenAiCompatibleTtsAdapter implements TextToSpeechPort {

    private final @NonNull HttpClient ttsHttpClient;
    private final @NonNull ObjectMapper objectMapper;
    private final @NonNull TtsClientProperties properties;
    private final @NonNull TtsAudioNormalizer audioNormalizer;
    private final @NonNull HttpClientTracingSupport tracingSupport;

    @Override
    public byte[] synthesize(CallId callId, String text, AudioFormat targetFormat) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(text, "text cannot be null");
        Objects.requireNonNull(targetFormat, "targetFormat cannot be null");

        if (text.isBlank()) {
            return new byte[0];
        }

        URI endpoint = URI.create(properties.endpointUrl());
        try {
            TtsSpeechRequestDto requestDto =
                    new TtsSpeechRequestDto(
                            properties.model(),
                            text,
                            properties.voice(),
                            properties.responseFormat());
            byte[] payloadBytes = objectMapper.writeValueAsBytes(requestDto);

            HttpRequest.Builder requestBuilder =
                    HttpRequest.newBuilder(endpoint)
                            .timeout(properties.timeout())
                            .header("Content-Type", "application/json")
                            .header("Accept", "audio/*")
                            .POST(HttpRequest.BodyPublishers.ofByteArray(payloadBytes));

            if (!properties.apiKey().isBlank()) {
                requestBuilder.header("Authorization", "Bearer " + properties.apiKey());
            }
            tracingSupport.injectTraceHeaders(requestBuilder);

            HttpRequest request = requestBuilder.build();
            HttpResponse<byte[]> response =
                    tracingSupport.executeObserved(
                            "tts.audio.speech",
                            "POST",
                            endpoint.toString(),
                            () -> sendHttpRequest(request));

            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                log.warn(
                        "TTS endpoint returned non-success status: callId={}, status={}, uri={}",
                        callId,
                        status,
                        endpoint);
                return new byte[0];
            }

            byte[] responseBody = response.body();
            if (responseBody == null || responseBody.length == 0) {
                return new byte[0];
            }

            return audioNormalizer.normalize(
                    responseBody, targetFormat, properties.sourceSampleRateHz());
        } catch (IOException | UncheckedIOException | IllegalArgumentException ex) {
            if (Thread.currentThread().isInterrupted()) {
                log.debug("TTS synthesis interrupted: callId={}", callId);
                return new byte[0];
            }
            log.warn(
                    "TTS synthesis failed (fail-open): callId={}, uri={}, error={}",
                    callId,
                    endpoint,
                    ex.getMessage());
            return new byte[0];
        } catch (RuntimeException ex) {
            if (Thread.currentThread().isInterrupted()) {
                log.debug("TTS synthesis interrupted: callId={}", callId);
                return new byte[0];
            }
            log.warn("Unexpected TTS failure (fail-open): callId={}, uri={}", callId, endpoint, ex);
            return new byte[0];
        }
    }

    private HttpResponse<byte[]> sendHttpRequest(HttpRequest request) {
        try {
            return ttsHttpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while awaiting TTS response", ex);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
