package com.voicepulse.shared.infrastructure.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class TailSamplingSpanProcessorTest {

    private static final AttributeKey<Boolean> TAIL_SAMPLE_KEY =
            AttributeKey.booleanKey(W3cTraceConstants.TAIL_SAMPLE_ELIGIBLE_ATTRIBUTE);

    @Test
    void shouldTagSlowSpanAsTailSampleEligible() {
        TailSamplingSpanProcessor processor = new TailSamplingSpanProcessor(Duration.ofMillis(100));
        ReadWriteSpan span = mock(ReadWriteSpan.class);
        SpanData data = mock(SpanData.class);

        when(span.toSpanData()).thenReturn(data);
        when(data.getStartEpochNanos()).thenReturn(0L);
        when(data.getEndEpochNanos()).thenReturn(Duration.ofMillis(150).toNanos());
        when(data.getStatus()).thenReturn(StatusData.ok());

        processor.onEnding(span);

        verify(span).setAttribute(TAIL_SAMPLE_KEY, true);
    }

    @Test
    void shouldTagErrorSpanAsTailSampleEligibleEvenWhenFast() {
        TailSamplingSpanProcessor processor = new TailSamplingSpanProcessor(Duration.ofMillis(500));
        ReadWriteSpan span = mock(ReadWriteSpan.class);
        SpanData data = mock(SpanData.class);

        when(span.toSpanData()).thenReturn(data);
        when(data.getStartEpochNanos()).thenReturn(0L);
        when(data.getEndEpochNanos()).thenReturn(Duration.ofMillis(5).toNanos());
        when(data.getStatus()).thenReturn(StatusData.error());

        processor.onEnding(span);

        verify(span).setAttribute(TAIL_SAMPLE_KEY, true);
    }

    @Test
    void shouldNotTagFastOkSpan() {
        TailSamplingSpanProcessor processor = new TailSamplingSpanProcessor(Duration.ofMillis(500));
        ReadWriteSpan span = mock(ReadWriteSpan.class);
        SpanData data = mock(SpanData.class);

        when(span.toSpanData()).thenReturn(data);
        when(data.getStartEpochNanos()).thenReturn(0L);
        when(data.getEndEpochNanos()).thenReturn(Duration.ofMillis(10).toNanos());
        when(data.getStatus()).thenReturn(StatusData.create(StatusCode.OK, "ok"));

        processor.onEnding(span);

        verify(span, never()).setAttribute(TAIL_SAMPLE_KEY, true);
    }

    @Test
    void shouldRejectNonPositiveThreshold() {
        assertThatThrownBy(() -> new TailSamplingSpanProcessor(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TailSamplingSpanProcessor(Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new TailSamplingSpanProcessor(Duration.ofMillis(10)).isOnEndingRequired())
                .isTrue();
    }
}
