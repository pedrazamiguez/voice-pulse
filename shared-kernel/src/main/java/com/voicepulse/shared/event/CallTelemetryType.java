package com.voicepulse.shared.event;

/**
 * Telemetry categories emitted over {@code telephony.calls.control} for real-time caller Softphone
 * state and live transcript caption updates.
 */
public enum CallTelemetryType {
    CALL_STATE,
    BOT_TRANSCRIPT,
    USER_TRANSCRIPT,
    HANDOFF_QUEUED,
    HANDOFF_CONNECTED,
    HANDOFF_COMPLETED
}
