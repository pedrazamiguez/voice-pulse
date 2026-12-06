package com.voicepulse.conversation.infrastructure.tts.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Objects;

/** OpenAI-compatible {@code /v1/audio/speech} JSON request payload. */
public record TtsSpeechRequestDto(
        String model,
        String input,
        String voice,
        @JsonProperty("response_format") String responseFormat) {

    public TtsSpeechRequestDto {
        Objects.requireNonNull(model, "model cannot be null");
        Objects.requireNonNull(input, "input cannot be null");
        Objects.requireNonNull(voice, "voice cannot be null");
        Objects.requireNonNull(responseFormat, "responseFormat cannot be null");
    }
}
