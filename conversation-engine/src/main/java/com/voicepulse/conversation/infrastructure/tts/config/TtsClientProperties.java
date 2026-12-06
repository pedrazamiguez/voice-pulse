package com.voicepulse.conversation.infrastructure.tts.config;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast configuration properties mapped to {@code voicepulse.conversation.tts}.
 *
 * <p>Default values are supplied exclusively via {@code ${ENV_VAR:fallback}} expressions in {@code
 * application.yml}.
 */
@ConfigurationProperties(prefix = "voicepulse.conversation.tts")
public record TtsClientProperties(
        TtsProcessingMode mode,
        String endpointUrl,
        String model,
        String voice,
        String responseFormat,
        int sourceSampleRateHz,
        Duration timeout,
        String apiKey) {

    public TtsClientProperties {
        if (mode == null) {
            throw new IllegalArgumentException("mode must not be null");
        }
        endpointUrl = validateUrl(endpointUrl);
        model = validateNonBlank("model", model);
        voice = validateNonBlank("voice", voice);
        responseFormat = validateNonBlank("responseFormat", responseFormat);
        if (sourceSampleRateHz <= 0) {
            throw new IllegalArgumentException(
                    "sourceSampleRateHz must be positive, but was: " + sourceSampleRateHz);
        }
        validateTimeout(timeout);
        apiKey = (apiKey == null) ? "" : apiKey.trim();
    }

    private static String validateUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("endpointUrl must not be null or blank");
        }
        String trimmed = url.trim();
        URI parsed;
        try {
            parsed = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("endpointUrl must be a valid URI: " + trimmed, ex);
        }
        String scheme = parsed.getScheme();
        if (scheme == null
                || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))
                || parsed.getHost() == null
                || parsed.getHost().isBlank()) {
            throw new IllegalArgumentException(
                    "endpointUrl must be a valid HTTP/HTTPS URL: " + trimmed);
        }
        return trimmed;
    }

    private static String validateNonBlank(String fieldName, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new IllegalArgumentException(fieldName + " must not contain CR or LF characters");
        }
        return value.trim();
    }

    private static void validateTimeout(Duration timeout) {
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive, but was: " + timeout);
        }
    }
}
