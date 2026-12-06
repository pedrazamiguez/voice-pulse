package com.voicepulse.gateway.domain.ports.inbound;

import com.voicepulse.gateway.domain.model.BotAudioDeliveryOutcome;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;

/**
 * Driving inbound use case port for delivering synthesized bot TTS audio frames to an active caller
 * session while honoring bridge preemption and session lifecycle guards.
 */
public interface DeliverBotAudioUseCase {

    /**
     * Evaluates session state and delivers a synthesized outbound audio chunk to the caller.
     *
     * @param envelope outbound audio chunk envelope consumed from {@code telephony.calls.outbound}
     * @return deterministic domain outcome describing delivery or suppression
     */
    BotAudioDeliveryOutcome deliverBotAudio(OutboundAudioChunkEnvelope envelope);
}
