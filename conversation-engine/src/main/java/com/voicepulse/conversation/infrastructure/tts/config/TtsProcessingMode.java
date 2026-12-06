package com.voicepulse.conversation.infrastructure.tts.config;

/** Execution strategy mode for Text-to-Speech synthesis in Conversation Engine. */
public enum TtsProcessingMode {
    /** Deterministic zero-network mock PCM synthesis for offline tests and load benchmarks. */
    MOCK,
    /** Live HTTP JSON synthesis against OpenAI-compatible {@code /v1/audio/speech} endpoints. */
    LIVE
}
