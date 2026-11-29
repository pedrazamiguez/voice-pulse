package com.voicepulse.shared.infrastructure.tracing;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.internal.ExtendedSpanProcessor;
import java.time.Duration;
import java.util.Objects;

/**
 * OpenTelemetry {@link ExtendedSpanProcessor} that tags spans eligible for downstream collector
 * tail-sampling when they exceed a configured latency threshold or terminate with {@link
 * StatusCode#ERROR}.
 */
public final class TailSamplingSpanProcessor implements ExtendedSpanProcessor {

    private static final AttributeKey<Boolean> TAIL_SAMPLE_ELIGIBLE_KEY =
            AttributeKey.booleanKey(W3cTraceConstants.TAIL_SAMPLE_ELIGIBLE_ATTRIBUTE);

    private final long slowSpanThresholdNanos;

    public TailSamplingSpanProcessor(Duration slowSpanThreshold) {
        Objects.requireNonNull(slowSpanThreshold, "slowSpanThreshold must not be null");
        if (slowSpanThreshold.isZero() || slowSpanThreshold.isNegative()) {
            throw new IllegalArgumentException(
                    "slowSpanThreshold must be positive, got: " + slowSpanThreshold);
        }
        this.slowSpanThresholdNanos = slowSpanThreshold.toNanos();
    }

    @Override
    public void onStart(Context parentContext, ReadWriteSpan span) {
        // Tail-sampling eligibility is evaluated on span completion.
    }

    @Override
    public boolean isStartRequired() {
        return false;
    }

    @Override
    public void onEnding(ReadWriteSpan span) {
        SpanData data = span.toSpanData();
        long durationNanos = data.getEndEpochNanos() - data.getStartEpochNanos();
        boolean isError = data.getStatus().getStatusCode() == StatusCode.ERROR;
        boolean isSlow = durationNanos >= slowSpanThresholdNanos;
        if (isError || isSlow) {
            span.setAttribute(TAIL_SAMPLE_ELIGIBLE_KEY, true);
        }
    }

    @Override
    public boolean isOnEndingRequired() {
        return true;
    }

    @Override
    public void onEnd(ReadableSpan span) {
        // Attributes cannot be mutated in onEnd; handled in onEnding.
    }

    @Override
    public boolean isEndRequired() {
        return false;
    }
}
