package com.voicepulse.conversation.infrastructure.stt.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * JSON response DTO returned by OpenAI-compatible {@code /v1/audio/transcriptions} endpoints.
 *
 * @param text recognized transcription text
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SttTranscriptionResponseDto(String text) {}
