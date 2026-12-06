package com.voicepulse.conversation.domain.vad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.shared.model.AudioFormat;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SpeechUtteranceBuffer & BufferedUtterance Pure Domain Tests")
class SpeechUtteranceBufferTest {

    @Test
    @DisplayName("Rejects pure silence and sub-threshold noise frames")
    void append_rejectsSilenceAndSubThresholdNoise() {
        SpeechUtteranceBuffer buffer =
                new SpeechUtteranceBuffer(new SpeechUtteranceBufferConfig(500.0, 2, 15_000L, 500L));
        byte[] silence = SyntheticAudioTestFactory.generateSilenceFrame();
        byte[] lowNoise = SyntheticAudioTestFactory.generateWhiteNoiseFrame((short) 200, 42L);

        VadEvaluationResult silenceResult = new VadEvaluationResult(0.0, 0.0, false, 20L, false);
        VadEvaluationResult belowNoiseGateResult =
                new VadEvaluationResult(450.0, 0.2, true, 0L, false);

        assertThat(buffer.append(silence, AudioFormat.PCM_16KHZ_MONO, silenceResult)).isFalse();
        assertThat(buffer.append(lowNoise, AudioFormat.PCM_16KHZ_MONO, belowNoiseGateResult))
                .isFalse();
        assertThat(buffer.isEmpty()).isTrue();
        assertThat(buffer.bufferedBytes()).isZero();
        assertThat(buffer.speechFrameCount()).isZero();
        assertThat(buffer.drain()).isEmpty();
    }

    @Test
    @DisplayName("Discards isolated single-frame transient clicks when followed by silence")
    void append_discardsIsolatedTransientClicks() {
        SpeechUtteranceBuffer buffer =
                new SpeechUtteranceBuffer(new SpeechUtteranceBufferConfig(500.0, 2, 15_000L, 500L));
        byte[] clickFrame = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 4000);
        byte[] silenceFrame = SyntheticAudioTestFactory.generateSilenceFrame();

        VadEvaluationResult speechVad = new VadEvaluationResult(2000.0, 0.8, true, 0L, false);
        VadEvaluationResult silenceVad = new VadEvaluationResult(0.0, 0.0, false, 20L, false);

        assertThat(buffer.append(clickFrame, AudioFormat.PCM_16KHZ_MONO, speechVad)).isTrue();
        assertThat(buffer.speechFrameCount()).isEqualTo(1);

        // Silence immediately resets unconfirmed onset
        assertThat(buffer.append(silenceFrame, AudioFormat.PCM_16KHZ_MONO, silenceVad)).isFalse();
        assertThat(buffer.isEmpty()).isTrue();
        assertThat(buffer.bufferedBytes()).isZero();
        assertThat(buffer.speechFrameCount()).isZero();
        assertThat(buffer.drain()).isEmpty();

        // Also test draining directly after 1 frame without trailing silence
        assertThat(buffer.append(clickFrame, AudioFormat.PCM_16KHZ_MONO, speechVad)).isTrue();
        assertThat(buffer.drain()).isEmpty();
        assertThat(buffer.isEmpty()).isTrue();
    }

    @Test
    @DisplayName(
            "Accumulates active speech, preserves inter-word pauses, and strips trailing silence")
    void appendAndDrain_preservesInterWordSilenceAndStripsTrailingSilence() {
        SpeechUtteranceBuffer buffer =
                new SpeechUtteranceBuffer(new SpeechUtteranceBufferConfig(500.0, 2, 15_000L, 500L));
        byte[] speechFrame1 = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 6000);
        byte[] speechFrame2 = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 8000);
        byte[] silenceFrame = SyntheticAudioTestFactory.generateSilenceFrame();

        VadEvaluationResult speechVad1 = new VadEvaluationResult(1500.0, 0.7, true, 0L, false);
        VadEvaluationResult speechVad2 = new VadEvaluationResult(2500.0, 0.9, true, 0L, false);
        VadEvaluationResult silenceVad = new VadEvaluationResult(0.0, 0.0, false, 20L, false);

        // Word 1: 2 frames
        assertThat(buffer.append(speechFrame1, AudioFormat.PCM_16KHZ_MONO, speechVad1)).isTrue();
        assertThat(buffer.append(speechFrame1, AudioFormat.PCM_16KHZ_MONO, speechVad1)).isTrue();
        // Inter-word pause: 2 frames (40 ms)
        assertThat(buffer.append(silenceFrame, AudioFormat.PCM_16KHZ_MONO, silenceVad)).isFalse();
        assertThat(buffer.append(silenceFrame, AudioFormat.PCM_16KHZ_MONO, silenceVad)).isFalse();
        // Word 2: 2 frames -> flushes inter-word pause + speech
        assertThat(buffer.append(speechFrame2, AudioFormat.PCM_16KHZ_MONO, speechVad2)).isTrue();
        assertThat(buffer.append(speechFrame2, AudioFormat.PCM_16KHZ_MONO, speechVad2)).isTrue();
        // Trailing silence: 5 frames (100 ms) -> must be stripped on drain
        for (int i = 0; i < 5; i++) {
            assertThat(buffer.append(silenceFrame, AudioFormat.PCM_16KHZ_MONO, silenceVad))
                    .isFalse();
        }

        Optional<BufferedUtterance> drained = buffer.drain();
        assertThat(drained).isPresent();
        BufferedUtterance utterance = drained.get();

        // 4 speech frames + 2 inter-word silence frames = 6 * 640 = 3840 bytes
        assertThat(utterance.pcmData()).hasSize(6 * 640);
        assertThat(utterance.format()).isEqualTo(AudioFormat.PCM_16KHZ_MONO);
        assertThat(utterance.speechFrameCount()).isEqualTo(4);
        assertThat(utterance.peakRmsEnergy()).isEqualTo(2500.0);
        assertThat(utterance.truncated()).isFalse();

        // Draining resets the buffer completely
        assertThat(buffer.isEmpty()).isTrue();
        assertThat(buffer.bufferedBytes()).isZero();
        assertThat(buffer.speechFrameCount()).isZero();
    }

    @Test
    @DisplayName("Enforces maximum utterance duration byte cap and marks utterance truncated")
    void append_enforcesMaxUtteranceDurationCap() {
        // 100 ms at 16 kHz mono = 3200 bytes = 5 frames of 640 bytes
        SpeechUtteranceBuffer buffer =
                new SpeechUtteranceBuffer(new SpeechUtteranceBufferConfig(500.0, 2, 100L, 40L));
        byte[] speechFrame = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 7000);
        VadEvaluationResult speechVad = new VadEvaluationResult(2200.0, 0.85, true, 0L, false);

        for (int i = 0; i < 5; i++) {
            assertThat(buffer.append(speechFrame, AudioFormat.PCM_16KHZ_MONO, speechVad)).isTrue();
        }
        assertThat(buffer.isTruncated()).isFalse();

        // 6th frame exceeds 100 ms cap
        assertThat(buffer.append(speechFrame, AudioFormat.PCM_16KHZ_MONO, speechVad)).isFalse();
        assertThat(buffer.isTruncated()).isTrue();
        assertThat(buffer.bufferedBytes()).isEqualTo(3200);

        BufferedUtterance utterance = buffer.drain().orElseThrow();
        assertThat(utterance.pcmData()).hasSize(3200);
        assertThat(utterance.speechFrameCount()).isEqualTo(5);
        assertThat(utterance.truncated()).isTrue();
    }

    @Test
    @DisplayName("clear discards buffered PCM, resets counters, and allows fresh format")
    void clear_discardsBufferedPcmAndResetsState() {
        SpeechUtteranceBuffer buffer = new SpeechUtteranceBuffer();
        byte[] speechFrame = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 7000);
        VadEvaluationResult speechVad = new VadEvaluationResult(2000.0, 0.8, true, 0L, false);

        buffer.append(speechFrame, AudioFormat.PCM_16KHZ_MONO, speechVad);
        buffer.append(speechFrame, AudioFormat.PCM_16KHZ_MONO, speechVad);
        assertThat(buffer.isEmpty()).isFalse();
        assertThat(buffer.bufferedBytes()).isEqualTo(1280);

        buffer.clear();

        assertThat(buffer.isEmpty()).isTrue();
        assertThat(buffer.bufferedBytes()).isZero();
        assertThat(buffer.speechFrameCount()).isZero();
        assertThat(buffer.isTruncated()).isFalse();
        assertThat(buffer.drain()).isEmpty();
    }

    @Test
    @DisplayName("Rejects AudioFormat mismatches and unaligned PCM inputs")
    void append_rejectsFormatMismatchAndInvalidInputs() {
        SpeechUtteranceBuffer buffer = new SpeechUtteranceBuffer();
        byte[] speechFrame = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 7000);
        VadEvaluationResult speechVad = new VadEvaluationResult(2000.0, 0.8, true, 0L, false);

        buffer.append(speechFrame, AudioFormat.PCM_16KHZ_MONO, speechVad);

        assertThatThrownBy(() -> buffer.append(speechFrame, AudioFormat.PCM_8KHZ_MONO, speechVad))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("mismatch");

        assertThatThrownBy(() -> buffer.append(new byte[3], AudioFormat.PCM_16KHZ_MONO, speechVad))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sample-aligned");

        assertThatThrownBy(() -> buffer.append(new byte[0], AudioFormat.PCM_16KHZ_MONO, speechVad))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("non-empty");
    }

    @Test
    @DisplayName("BufferedUtterance defensively clones PCM byte arrays and validates invariants")
    void bufferedUtterance_defensivelyClonesPcmBytes() {
        byte[] source = new byte[] {1, 2, 3, 4};
        BufferedUtterance utterance =
                new BufferedUtterance(source, AudioFormat.PCM_16KHZ_MONO, 1, 1000.0, false);

        source[0] = 99;
        byte[] returned = utterance.pcmData();
        assertThat(returned).containsExactly(1, 2, 3, 4);

        returned[1] = 88;
        assertThat(utterance.pcmData()).containsExactly(1, 2, 3, 4);
    }

    @Test
    @DisplayName("Config and BufferedUtterance reject invalid parameters fail-fast")
    void domainRecords_rejectInvalidParameters() {
        assertThatThrownBy(() -> new SpeechUtteranceBufferConfig(0.0, 2, 15_000L, 500L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SpeechUtteranceBufferConfig(500.0, 0, 15_000L, 500L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SpeechUtteranceBufferConfig(500.0, 2, 0L, 0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SpeechUtteranceBufferConfig(500.0, 2, 1000L, 1500L))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(
                        () ->
                                new BufferedUtterance(
                                        new byte[4], AudioFormat.PCM_16KHZ_MONO, 0, 500.0, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                new BufferedUtterance(
                                        new byte[4], AudioFormat.PCM_16KHZ_MONO, 1, -1.0, false))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
