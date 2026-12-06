package com.voicepulse.conversation.infrastructure.tts;

import com.voicepulse.conversation.domain.audio.PcmResampler;
import com.voicepulse.shared.model.AudioFormat;
import java.util.Arrays;
import java.util.Objects;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Normalizes TTS provider audio responses (raw Linear PCM or RIFF/WAVE containers at arbitrary
 * sample rates and mono/stereo channel layouts) into 16-bit signed Little-Endian Mono Linear PCM at
 * the target telephony sample rate.
 */
@Component
@RequiredArgsConstructor
public class TtsAudioNormalizer {

    private static final int SUPPORTED_BIT_DEPTH = 16;
    private static final int MONO_FRAME_BYTES = 2;
    private static final int STEREO_FRAME_BYTES = 4;

    private final @NonNull WavHeaderStripper wavHeaderStripper;
    private final @NonNull PcmResampler pcmResampler;

    /**
     * Normalizes raw or WAV-wrapped TTS audio into target mono 16-bit Little-Endian Linear PCM.
     *
     * @param rawAudio raw bytes returned by the TTS HTTP endpoint
     * @param targetFormat desired telephony target format
     * @param configuredSourceSampleRateHz configured sample rate used when {@code rawAudio} has no
     *     WAV header
     * @return 16-bit sample-aligned mono Linear PCM at {@code targetFormat.sampleRateHz()}
     */
    public byte[] normalize(
            byte[] rawAudio, AudioFormat targetFormat, int configuredSourceSampleRateHz) {
        Objects.requireNonNull(rawAudio, "rawAudio cannot be null");
        Objects.requireNonNull(targetFormat, "targetFormat cannot be null");
        if (configuredSourceSampleRateHz <= 0) {
            throw new IllegalArgumentException(
                    "configuredSourceSampleRateHz must be positive: "
                            + configuredSourceSampleRateHz);
        }
        if (rawAudio.length == 0) {
            return new byte[0];
        }

        byte[] pcm;
        int channels;
        int sourceSampleRateHz;

        if (wavHeaderStripper.isWavContainer(rawAudio)) {
            ParsedWavAudio parsed = wavHeaderStripper.strip(rawAudio);
            if (parsed.bitsPerSample() != SUPPORTED_BIT_DEPTH) {
                throw new IllegalArgumentException(
                        "Unsupported WAV bit depth (expected 16-bit): " + parsed.bitsPerSample());
            }
            pcm = parsed.pcmData();
            channels = parsed.channels();
            sourceSampleRateHz = parsed.sampleRateHz();
        } else {
            pcm = rawAudio;
            channels = 1;
            sourceSampleRateHz = configuredSourceSampleRateHz;
        }

        byte[] monoPcm = downmixAndAlign(pcm, channels);
        if (monoPcm.length == 0) {
            return new byte[0];
        }

        if (sourceSampleRateHz == targetFormat.sampleRateHz()) {
            return monoPcm;
        }
        return pcmResampler.resampleMono16BitLe(
                monoPcm, sourceSampleRateHz, targetFormat.sampleRateHz());
    }

    private byte[] downmixAndAlign(byte[] pcm, int channels) {
        if (channels == 1) {
            int alignedLength = pcm.length - (pcm.length % MONO_FRAME_BYTES);
            if (alignedLength <= 0) {
                return new byte[0];
            }
            return (alignedLength == pcm.length) ? pcm.clone() : Arrays.copyOf(pcm, alignedLength);
        }
        if (channels == 2) {
            int alignedLength = pcm.length - (pcm.length % STEREO_FRAME_BYTES);
            if (alignedLength <= 0) {
                return new byte[0];
            }
            byte[] alignedStereo =
                    (alignedLength == pcm.length) ? pcm : Arrays.copyOf(pcm, alignedLength);
            return pcmResampler.downmixStereoToMono(alignedStereo);
        }
        throw new IllegalArgumentException("Unsupported WAV channel count: " + channels);
    }
}
