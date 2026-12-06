package com.voicepulse.gateway.domain.ports.outbound;

import com.voicepulse.shared.model.CallSessionId;

/**
 * Driven outbound port implemented by the WebSocket transport adapter to deliver synthesized bot
 * PCM audio frames to a connected caller session.
 */
public interface BotAudioDeliveryPort {

    /**
     * Delivers a raw 16 kHz Linear PCM frame to the active caller WebSocket session.
     *
     * @param sessionId target call session identifier
     * @param pcmData non-empty 16-bit PCM audio frame bytes
     * @return {@code true} if the frame was accepted by the outbound transport sink
     */
    boolean deliverAudioFrame(CallSessionId sessionId, byte[] pcmData);
}
