package com.voicepulse.conversation.infrastructure.stt.config;

/** Execution strategy mode for Speech-to-Text transcription in Conversation Engine. */
public enum SttProcessingMode {
    /** Deterministic zero-network mock transcription for offline tests and load benchmarks. */
    MOCK,
    /** Live HTTP multipart transcription against OpenAI-compatible STT endpoints. */
    LIVE
}
