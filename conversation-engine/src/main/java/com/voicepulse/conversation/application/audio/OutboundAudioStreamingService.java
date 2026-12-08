package com.voicepulse.conversation.application.audio;

import com.voicepulse.conversation.domain.audio.PcmFrameChunker;
import com.voicepulse.conversation.domain.ports.outbound.OutboundAudioPublisherPort;
import com.voicepulse.conversation.domain.ports.outbound.TextToSpeechPort;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Application service orchestrating asynchronous Text-to-Speech synthesis, 20 ms Linear PCM frame
 * chunking, and interruptible outbound Kafka streaming over Java 21 Virtual Threads.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutboundAudioStreamingService {

    private static final Runnable NO_OP_CALLBACK = () -> {};

    private final @NonNull TextToSpeechPort textToSpeechPort;
    private final @NonNull OutboundAudioPublisherPort outboundAudioPublisherPort;
    private final @NonNull OutboundPlaybackRegistry playbackRegistry;
    private final @NonNull PcmFrameChunker pcmFrameChunker;
    private final @NonNull ExecutorService ttsVirtualThreadExecutor;

    /**
     * Asynchronously synthesizes {@code text} into 16 kHz Mono PCM and streams 20 ms chunks for the
     * newly allocated turn.
     *
     * @param callId unique call identifier
     * @param text bot response text to synthesize
     * @param timestamp base timestamp for outbound frames
     */
    public void streamResponseAsync(CallId callId, String text, Instant timestamp) {
        streamResponseAsync(callId, text, timestamp, NO_OP_CALLBACK);
    }

    /**
     * Asynchronously synthesizes {@code text} into 16 kHz Mono PCM, streams 20 ms chunks, and
     * invokes {@code onPlaybackComplete} fail-open once streaming finishes, fails, or is cancelled.
     *
     * @param callId unique call identifier
     * @param text bot response text to synthesize
     * @param timestamp base timestamp for outbound frames
     * @param onPlaybackComplete callback invoked fail-open on all terminal paths
     */
    public void streamResponseAsync(
            CallId callId, String text, Instant timestamp, Runnable onPlaybackComplete) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(text, "text cannot be null");
        Objects.requireNonNull(timestamp, "timestamp cannot be null");
        Objects.requireNonNull(onPlaybackComplete, "onPlaybackComplete cannot be null");

        if (text.isBlank()) {
            runFailOpenCallback(callId, 0L, onPlaybackComplete);
            return;
        }

        long turnId = playbackRegistry.beginTurn(callId);
        try {
            Future<?> future =
                    ttsVirtualThreadExecutor.submit(
                            () -> streamTurn(callId, turnId, text, timestamp, onPlaybackComplete));
            playbackRegistry.attachTask(callId, turnId, future);
        } catch (RejectedExecutionException ex) {
            playbackRegistry.cancelActiveTurn(callId);
            log.warn(
                    "TTS executor rejected outbound audio streaming task: callId={}, turnId={}",
                    callId,
                    turnId,
                    ex);
            runFailOpenCallback(callId, turnId, onPlaybackComplete);
        }
    }

    /**
     * Immediately cancels any active TTS synthesis or chunk emission for {@code callId}.
     *
     * @param callId unique call identifier
     */
    public void cancelPlayback(CallId callId) {
        Objects.requireNonNull(callId, "callId cannot be null");
        if (playbackRegistry.cancelActiveTurn(callId)) {
            log.info("Cancelled active outbound TTS playback: callId={}", callId);
        }
    }

    /**
     * Cancels any active playback and evicts per-call state upon call termination.
     *
     * @param callId unique call identifier
     */
    public void evictCall(CallId callId) {
        Objects.requireNonNull(callId, "callId cannot be null");
        playbackRegistry.evict(callId);
    }

    private void streamTurn(
            CallId callId,
            long turnId,
            String text,
            Instant timestamp,
            Runnable onPlaybackComplete) {
        try {
            if (isInterruptedOrCancelled(callId, turnId)) {
                return;
            }

            byte[] pcmBytes;
            try {
                pcmBytes = textToSpeechPort.synthesize(callId, text, AudioFormat.PCM_16KHZ_MONO);
            } catch (RuntimeException ex) {
                log.warn(
                        "TTS synthesis failed (fail-open): callId={}, turnId={}",
                        callId,
                        turnId,
                        ex);
                return;
            }

            if (isInterruptedOrCancelled(callId, turnId)) {
                log.debug(
                        "Dropping synthesized TTS audio for cancelled turn: callId={}, turnId={}",
                        callId,
                        turnId);
                return;
            }

            if (pcmBytes == null || pcmBytes.length == 0) {
                return;
            }

            List<byte[]> frames = pcmFrameChunker.chunk(pcmBytes, AudioFormat.PCM_16KHZ_MONO);
            if (frames.isEmpty()) {
                return;
            }

            int totalFrames = frames.size();
            for (int i = 0; i < totalFrames; i++) {
                if (isInterruptedOrCancelled(callId, turnId)) {
                    log.debug(
                            "Stopped outbound PCM emission mid-stream: callId={}, turnId={},"
                                    + " emitted={}/{}",
                            callId,
                            turnId,
                            i,
                            totalFrames);
                    return;
                }

                Instant frameTimestamp =
                        timestamp.plusMillis((long) i * PcmFrameChunker.DEFAULT_FRAME_DURATION_MS);
                boolean isFinalChunk = (i == totalFrames - 1);
                OutboundAudioChunkEnvelope envelope =
                        new OutboundAudioChunkEnvelope(
                                callId, turnId, i, frameTimestamp, frames.get(i), isFinalChunk);

                try {
                    outboundAudioPublisherPort.publish(envelope);
                } catch (RuntimeException ex) {
                    log.warn(
                            "Outbound audio publish failed (fail-open): callId={}, turnId={},"
                                    + " seq={}",
                            callId,
                            turnId,
                            i,
                            ex);
                    return;
                }
            }
        } finally {
            playbackRegistry.clearTaskIfCurrent(callId, turnId);
            runFailOpenCallback(callId, turnId, onPlaybackComplete);
        }
    }

    private void runFailOpenCallback(CallId callId, long turnId, Runnable onPlaybackComplete) {
        try {
            onPlaybackComplete.run();
        } catch (RuntimeException ex) {
            log.warn(
                    "Outbound playback completion callback failed (fail-open): callId={},"
                            + " turnId={}",
                    callId,
                    turnId,
                    ex);
        }
    }

    private boolean isInterruptedOrCancelled(CallId callId, long turnId) {
        return Thread.currentThread().isInterrupted()
                || !playbackRegistry.isTurnActive(callId, turnId);
    }
}
