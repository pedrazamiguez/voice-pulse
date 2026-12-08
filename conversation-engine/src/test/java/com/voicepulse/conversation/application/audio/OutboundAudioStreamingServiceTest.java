package com.voicepulse.conversation.application.audio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voicepulse.conversation.domain.audio.PcmFrameChunker;
import com.voicepulse.conversation.domain.ports.outbound.OutboundAudioPublisherPort;
import com.voicepulse.conversation.domain.ports.outbound.TextToSpeechPort;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("OutboundAudioStreamingService Application Unit Tests")
class OutboundAudioStreamingServiceTest {

    @Mock private TextToSpeechPort textToSpeechPort;
    @Mock private OutboundAudioPublisherPort outboundAudioPublisherPort;

    @Captor private ArgumentCaptor<OutboundAudioChunkEnvelope> envelopeCaptor;

    private OutboundPlaybackRegistry playbackRegistry;
    private ExecutorService virtualThreadExecutor;
    private OutboundAudioStreamingService streamingService;

    @BeforeEach
    void setUp() {
        playbackRegistry = new OutboundPlaybackRegistry();
        virtualThreadExecutor = Executors.newVirtualThreadPerTaskExecutor();
        streamingService =
                new OutboundAudioStreamingService(
                        textToSpeechPort,
                        outboundAudioPublisherPort,
                        playbackRegistry,
                        new PcmFrameChunker(),
                        virtualThreadExecutor);
    }

    @AfterEach
    void tearDown() {
        virtualThreadExecutor.close();
    }

    @Test
    @DisplayName(
            "Synthesizes on Virtual Thread, slices into 640-byte chunks, and marks final chunk")
    void streamResponseAsync_slicesInto640ByteEnvelopesWithFinalFlag() {
        CallId callId = CallId.generate();
        Instant now = Instant.parse("2026-12-06T12:00:00Z");
        byte[] pcm = new byte[640 * 3 + 120];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = 0x11;
        }

        AtomicBoolean ranOnVirtualThread = new AtomicBoolean(false);
        when(textToSpeechPort.synthesize(
                        eq(callId), eq("Hello SkyWay"), eq(AudioFormat.PCM_16KHZ_MONO)))
                .thenAnswer(
                        invocation -> {
                            ranOnVirtualThread.set(Thread.currentThread().isVirtual());
                            return pcm;
                        });

        streamingService.streamResponseAsync(callId, "Hello SkyWay", now);

        await().atMost(Duration.ofSeconds(2))
                .untilAsserted(
                        () -> {
                            assertThat(ranOnVirtualThread).isTrue();
                            verify(outboundAudioPublisherPort, times(4))
                                    .publish(envelopeCaptor.capture());
                        });

        List<OutboundAudioChunkEnvelope> envelopes = envelopeCaptor.getAllValues();
        assertThat(envelopes).hasSize(4);
        for (int i = 0; i < envelopes.size(); i++) {
            OutboundAudioChunkEnvelope env = envelopes.get(i);
            assertThat(env.callId()).isEqualTo(callId);
            assertThat(env.turnId()).isEqualTo(1L);
            assertThat(env.sequenceNumber()).isEqualTo(i);
            assertThat(env.timestamp()).isEqualTo(now.plusMillis(i * 20L));
            assertThat(env.pcmData()).hasSize(640);
            assertThat(env.isFinalChunk()).isEqualTo(i == 3);
        }
    }

    @Test
    @DisplayName("Cancels remaining chunk emission immediately on mid-stream barge-in")
    void streamResponseAsync_midStreamCancel_stopsRemainingChunks() {
        CallId callId = CallId.generate();
        Instant now = Instant.parse("2026-12-06T12:01:00Z");
        byte[] pcm = new byte[640 * 5];

        when(textToSpeechPort.synthesize(eq(callId), any(), eq(AudioFormat.PCM_16KHZ_MONO)))
                .thenReturn(pcm);

        List<OutboundAudioChunkEnvelope> published = new ArrayList<>();
        doAnswer(
                        invocation -> {
                            OutboundAudioChunkEnvelope env = invocation.getArgument(0);
                            published.add(env);
                            if (env.sequenceNumber() == 1L) {
                                streamingService.cancelPlayback(callId);
                            }
                            return null;
                        })
                .when(outboundAudioPublisherPort)
                .publish(any(OutboundAudioChunkEnvelope.class));

        streamingService.streamResponseAsync(callId, "Long message", now);

        await().atMost(Duration.ofSeconds(2)).untilAsserted(() -> assertThat(published).hasSize(2));

        assertThat(published.get(0).sequenceNumber()).isEqualTo(0L);
        assertThat(published.get(1).sequenceNumber()).isEqualTo(1L);
        assertThat(playbackRegistry.isTurnActive(callId, 1L)).isFalse();
    }

    @Test
    @DisplayName(
            "Interrupts in-flight TTS synthesis Virtual Thread on cancelPlayback and drops frames")
    void streamResponseAsync_inFlightSynthesisCancelled_interruptsAndPublishesNothing()
            throws InterruptedException {
        CallId callId = CallId.generate();
        Instant now = Instant.parse("2026-12-06T12:02:00Z");

        CountDownLatch synthesisStarted = new CountDownLatch(1);
        AtomicBoolean wasInterrupted = new AtomicBoolean(false);
        CountDownLatch synthesisExited = new CountDownLatch(1);

        when(textToSpeechPort.synthesize(eq(callId), any(), eq(AudioFormat.PCM_16KHZ_MONO)))
                .thenAnswer(
                        invocation -> {
                            synthesisStarted.countDown();
                            try {
                                Thread.sleep(5000);
                            } catch (InterruptedException ex) {
                                wasInterrupted.set(true);
                                Thread.currentThread().interrupt();
                            } finally {
                                synthesisExited.countDown();
                            }
                            return new byte[640 * 3];
                        });

        streamingService.streamResponseAsync(callId, "Delayed TTS", now);
        assertThat(synthesisStarted.await(2, TimeUnit.SECONDS)).isTrue();

        streamingService.cancelPlayback(callId);

        assertThat(synthesisExited.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(wasInterrupted).isTrue();
        verify(outboundAudioPublisherPort, never()).publish(any());
    }

    @Test
    @DisplayName("Ignores blank text, empty PCM, and TTS or publisher runtime failures fail-open")
    void streamResponseAsync_blankOrFailures_operatesFailOpen() {
        CallId callId = CallId.generate();
        Instant now = Instant.now();

        streamingService.streamResponseAsync(callId, "   ", now);
        verify(textToSpeechPort, never()).synthesize(any(), any(), any());

        when(textToSpeechPort.synthesize(eq(callId), eq("empty"), any())).thenReturn(new byte[0]);
        streamingService.streamResponseAsync(callId, "empty", now);
        await().atMost(Duration.ofSeconds(2))
                .untilAsserted(
                        () -> verify(textToSpeechPort).synthesize(eq(callId), eq("empty"), any()));

        when(textToSpeechPort.synthesize(eq(callId), eq("tts-error"), any()))
                .thenThrow(new IllegalStateException("TTS down"));
        streamingService.streamResponseAsync(callId, "tts-error", now);
        await().atMost(Duration.ofSeconds(2))
                .untilAsserted(
                        () ->
                                verify(textToSpeechPort)
                                        .synthesize(eq(callId), eq("tts-error"), any()));

        when(textToSpeechPort.synthesize(eq(callId), eq("pub-error"), any()))
                .thenReturn(new byte[640 * 2]);
        doThrow(new IllegalStateException("Kafka down"))
                .when(outboundAudioPublisherPort)
                .publish(any());
        streamingService.streamResponseAsync(callId, "pub-error", now);

        await().atMost(Duration.ofSeconds(2))
                .untilAsserted(
                        () -> {
                            verify(textToSpeechPort).synthesize(eq(callId), eq("pub-error"), any());
                            verify(outboundAudioPublisherPort, times(1)).publish(any());
                        });

        streamingService.evictCall(callId);
        assertThat(playbackRegistry.activeCallCount()).isZero();
    }

    @Test
    @DisplayName(
            "Invokes onPlaybackComplete strictly after final PCM chunk and fail-open on all"
                    + " terminal paths")
    void streamResponseAsync_invokesOnPlaybackCompleteAfterFinalChunkAndFailOpen() {
        CallId callId = CallId.generate();
        Instant now = Instant.parse("2026-12-08T12:00:00Z");
        byte[] pcm = new byte[640 * 2];

        AtomicBoolean finalChunkPublishedBeforeCallback = new AtomicBoolean(false);
        AtomicBoolean finalChunkSeen = new AtomicBoolean(false);
        when(textToSpeechPort.synthesize(eq(callId), eq("Closing prompt"), any())).thenReturn(pcm);
        doAnswer(
                        invocation -> {
                            OutboundAudioChunkEnvelope env = invocation.getArgument(0);
                            if (env.isFinalChunk()) {
                                finalChunkSeen.set(true);
                            }
                            return null;
                        })
                .when(outboundAudioPublisherPort)
                .publish(any(OutboundAudioChunkEnvelope.class));

        CountDownLatch normalDone = new CountDownLatch(1);
        streamingService.streamResponseAsync(
                callId,
                "Closing prompt",
                now,
                () -> {
                    finalChunkPublishedBeforeCallback.set(finalChunkSeen.get());
                    normalDone.countDown();
                });

        await().atMost(Duration.ofSeconds(2))
                .untilAsserted(
                        () -> {
                            assertThat(normalDone.getCount()).isZero();
                            assertThat(finalChunkPublishedBeforeCallback).isTrue();
                        });

        // Blank text invokes callback immediately fail-open
        AtomicInteger failOpenCallbacks = new AtomicInteger(0);
        streamingService.streamResponseAsync(
                callId, "   ", now, failOpenCallbacks::incrementAndGet);
        assertThat(failOpenCallbacks.get()).isEqualTo(1);

        // TTS exception invokes callback fail-open
        when(textToSpeechPort.synthesize(eq(callId), eq("tts-err"), any()))
                .thenThrow(new IllegalStateException("TTS down"));
        streamingService.streamResponseAsync(
                callId, "tts-err", now, failOpenCallbacks::incrementAndGet);
        await().atMost(Duration.ofSeconds(2))
                .untilAsserted(() -> assertThat(failOpenCallbacks.get()).isEqualTo(2));

        // Empty PCM invokes callback fail-open
        when(textToSpeechPort.synthesize(eq(callId), eq("empty"), any())).thenReturn(new byte[0]);
        streamingService.streamResponseAsync(
                callId, "empty", now, failOpenCallbacks::incrementAndGet);
        await().atMost(Duration.ofSeconds(2))
                .untilAsserted(() -> assertThat(failOpenCallbacks.get()).isEqualTo(3));

        // Mid-stream cancellation invokes callback fail-open
        when(textToSpeechPort.synthesize(eq(callId), eq("cancel-mid"), any()))
                .thenReturn(new byte[640 * 3]);
        doAnswer(
                        invocation -> {
                            OutboundAudioChunkEnvelope env = invocation.getArgument(0);
                            if (env.sequenceNumber() == 0L) {
                                streamingService.cancelPlayback(callId);
                            }
                            return null;
                        })
                .when(outboundAudioPublisherPort)
                .publish(any(OutboundAudioChunkEnvelope.class));
        streamingService.streamResponseAsync(
                callId, "cancel-mid", now, failOpenCallbacks::incrementAndGet);

        await().atMost(Duration.ofSeconds(2))
                .untilAsserted(() -> assertThat(failOpenCallbacks.get()).isEqualTo(4));

        // RejectedExecutionException invokes callback fail-open synchronously
        ExecutorService rejectingExecutor = mock(ExecutorService.class);
        when(rejectingExecutor.submit(any(Runnable.class)))
                .thenThrow(new RejectedExecutionException("saturated"));
        OutboundAudioStreamingService rejectingService =
                new OutboundAudioStreamingService(
                        textToSpeechPort,
                        outboundAudioPublisherPort,
                        new OutboundPlaybackRegistry(),
                        new PcmFrameChunker(),
                        rejectingExecutor);
        AtomicBoolean rejectedCallbackRan = new AtomicBoolean(false);
        rejectingService.streamResponseAsync(
                callId, "rejected", now, () -> rejectedCallbackRan.set(true));
        assertThat(rejectedCallbackRan).isTrue();
    }
}
