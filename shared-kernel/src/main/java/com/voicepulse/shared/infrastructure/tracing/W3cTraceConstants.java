package com.voicepulse.shared.infrastructure.tracing;

/** Canonical W3C Trace Context header names and VoicePulse baggage/attribute keys. */
public final class W3cTraceConstants {

    public static final String TRACEPARENT_HEADER = "traceparent";
    public static final String TRACESTATE_HEADER = "tracestate";
    public static final String BAGGAGE_HEADER = "baggage";
    public static final String CALL_ID_BAGGAGE_KEY = "callId";
    public static final String TAIL_SAMPLE_ELIGIBLE_ATTRIBUTE = "voicepulse.tail_sample.eligible";

    private W3cTraceConstants() {}
}
