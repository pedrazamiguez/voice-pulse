package com.voicepulse.conversation.domain.ports.outbound;

import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;

/** Driven (outbound) port for synthesizing bot dialogue text into raw PCM audio frames. */
public interface TextToSpeechPort {

    /**
     * Synthesizes spoken audio for the given text in the target acoustic format.
     *
     * @param callId unique call identifier
     * @param text bot response text to synthesize
     * @param targetFormat desired output PCM audio format
     * @return raw PCM audio bytes
     */
    byte[] synthesize(CallId callId, String text, AudioFormat targetFormat);
}
