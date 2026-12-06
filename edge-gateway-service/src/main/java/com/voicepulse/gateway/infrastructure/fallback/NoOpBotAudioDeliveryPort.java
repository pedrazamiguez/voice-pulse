package com.voicepulse.gateway.infrastructure.fallback;

import com.voicepulse.gateway.domain.ports.outbound.BotAudioDeliveryPort;
import com.voicepulse.shared.model.CallSessionId;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

/**
 * GoF Null Object Pattern fallback for {@link BotAudioDeliveryPort} active when no concrete
 * WebSocket delivery adapter is present in the application context.
 */
@Slf4j
@Fallback
@Component
public class NoOpBotAudioDeliveryPort implements BotAudioDeliveryPort {

    @Override
    public boolean deliverAudioFrame(CallSessionId sessionId, byte[] pcmData) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        Objects.requireNonNull(pcmData, "pcmData cannot be null");
        log.debug(
                "NoOp BotAudioDeliveryPort ignoring outbound bot audio frame: callId={}, bytes={}",
                sessionId,
                pcmData.length);
        return false;
    }
}
