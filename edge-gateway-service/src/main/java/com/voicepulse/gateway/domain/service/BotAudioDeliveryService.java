package com.voicepulse.gateway.domain.service;

import com.voicepulse.gateway.domain.model.BotAudioDeliveryOutcome;
import com.voicepulse.gateway.domain.model.CallSession;
import com.voicepulse.gateway.domain.model.CallSessionState;
import com.voicepulse.gateway.domain.ports.inbound.DeliverBotAudioUseCase;
import com.voicepulse.gateway.domain.ports.outbound.BotAudioDeliveryPort;
import com.voicepulse.gateway.domain.ports.outbound.SessionRegistryPort;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Instant;
import java.util.Objects;

/**
 * Pure domain service coordinating outbound bot TTS audio delivery with exhaustive {@link
 * CallSessionState} preemption checks and empty end-of-turn sentinel suppression.
 */
public class BotAudioDeliveryService implements DeliverBotAudioUseCase {

    private final SessionRegistryPort sessionRegistry;
    private final BotAudioDeliveryPort botAudioDeliveryPort;

    public BotAudioDeliveryService(
            SessionRegistryPort sessionRegistry, BotAudioDeliveryPort botAudioDeliveryPort) {
        this.sessionRegistry =
                Objects.requireNonNull(sessionRegistry, "sessionRegistry cannot be null");
        this.botAudioDeliveryPort =
                Objects.requireNonNull(botAudioDeliveryPort, "botAudioDeliveryPort cannot be null");
    }

    @Override
    public BotAudioDeliveryOutcome deliverBotAudio(OutboundAudioChunkEnvelope envelope) {
        Objects.requireNonNull(envelope, "envelope cannot be null");

        CallSessionId sessionId = CallSessionId.fromCallId(envelope.callId());
        return sessionRegistry
                .findById(sessionId)
                .map(session -> evaluateAndDeliver(sessionId, session, envelope))
                .orElseGet(() -> new BotAudioDeliveryOutcome.SessionNotFound(sessionId));
    }

    private BotAudioDeliveryOutcome evaluateAndDeliver(
            CallSessionId sessionId, CallSession session, OutboundAudioChunkEnvelope envelope) {
        boolean canDeliver =
                session.canDeliverBotAudio(
                        envelope.turnId(),
                        envelope.isFinalChunk(),
                        envelope.pcmData().length > 0,
                        Instant.now());
        return switch (session.state()) {
            case CallSessionState.Bridged bridged ->
                    canDeliver
                            ? deliverActiveSession(sessionId, envelope)
                            : new BotAudioDeliveryOutcome.PreemptedByBridge(
                                    sessionId, bridged.operatorId());
            case CallSessionState.Disconnected ignored ->
                    new BotAudioDeliveryOutcome.SessionTerminated(sessionId);
            case CallSessionState.Connected ignored -> deliverActiveSession(sessionId, envelope);
            case CallSessionState.Streaming ignored -> deliverActiveSession(sessionId, envelope);
        };
    }

    private BotAudioDeliveryOutcome deliverActiveSession(
            CallSessionId sessionId, OutboundAudioChunkEnvelope envelope) {
        byte[] pcmData = envelope.pcmData();
        if (pcmData.length == 0) {
            return new BotAudioDeliveryOutcome.EmptySentinelIgnored(
                    sessionId, envelope.turnId(), envelope.sequenceNumber());
        }

        boolean delivered = botAudioDeliveryPort.deliverAudioFrame(sessionId, pcmData);
        if (delivered) {
            return new BotAudioDeliveryOutcome.Delivered(
                    sessionId, envelope.turnId(), envelope.sequenceNumber(), pcmData.length);
        }
        return new BotAudioDeliveryOutcome.TransportUnavailable(sessionId);
    }
}
