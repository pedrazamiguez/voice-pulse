package com.voicepulse.gateway.domain.service;

import com.voicepulse.gateway.domain.exception.CallSessionNotFoundException;
import com.voicepulse.gateway.domain.model.AudioFrameValidator;
import com.voicepulse.gateway.domain.model.CallSession;
import com.voicepulse.gateway.domain.model.CallSessionState;
import com.voicepulse.gateway.domain.model.DisconnectReason;
import com.voicepulse.gateway.domain.ports.inbound.IngestAudioChunkUseCase;
import com.voicepulse.gateway.domain.ports.inbound.InterruptPlaybackUseCase;
import com.voicepulse.gateway.domain.ports.inbound.ManageCallSessionUseCase;
import com.voicepulse.gateway.domain.ports.outbound.AudioFramePublisherPort;
import com.voicepulse.gateway.domain.ports.outbound.AudioPlaybackControlPort;
import com.voicepulse.gateway.domain.ports.outbound.CallControlPublisherPort;
import com.voicepulse.gateway.domain.ports.outbound.OperatorAudioBridgePort;
import com.voicepulse.gateway.domain.ports.outbound.SessionRegistryPort;
import com.voicepulse.shared.event.CallStarted;
import com.voicepulse.shared.event.CallTerminated;
import com.voicepulse.shared.model.AudioChunk;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure domain orchestration service implementing inbound telephony use cases.
 *
 * <p>Coordinates the {@link CallSession} aggregate, validates audio chunks, updates registry state,
 * publishes call lifecycle signaling, and dispatches outbound audio frames with zero framework
 * contamination.
 */
public class CallSessionService
        implements IngestAudioChunkUseCase, ManageCallSessionUseCase, InterruptPlaybackUseCase {

    private static final String SESSION_ID_NULL_MSG = "sessionId cannot be null";

    private final SessionRegistryPort sessionRegistry;
    private final AudioFramePublisherPort audioFramePublisher;
    private final AudioPlaybackControlPort audioPlaybackControlPort;
    private final OperatorAudioBridgePort operatorAudioBridgePort;
    private final CallControlPublisherPort callControlPublisherPort;

    public CallSessionService(
            SessionRegistryPort sessionRegistry,
            AudioFramePublisherPort audioFramePublisher,
            AudioPlaybackControlPort audioPlaybackControlPort,
            OperatorAudioBridgePort operatorAudioBridgePort,
            CallControlPublisherPort callControlPublisherPort) {
        this.sessionRegistry =
                Objects.requireNonNull(sessionRegistry, "sessionRegistry cannot be null");
        this.audioFramePublisher =
                Objects.requireNonNull(audioFramePublisher, "audioFramePublisher cannot be null");
        this.audioPlaybackControlPort =
                Objects.requireNonNull(
                        audioPlaybackControlPort, "audioPlaybackControlPort cannot be null");
        this.operatorAudioBridgePort =
                Objects.requireNonNull(
                        operatorAudioBridgePort, "operatorAudioBridgePort cannot be null");
        this.callControlPublisherPort =
                Objects.requireNonNull(
                        callControlPublisherPort, "callControlPublisherPort cannot be null");
    }

    @Override
    public CallSession startSession(CallSessionId sessionId) {
        Objects.requireNonNull(sessionId, SESSION_ID_NULL_MSG);
        Instant now = Instant.now();
        CallSession session = CallSession.start(sessionId, now);
        sessionRegistry.save(session);
        callControlPublisherPort.publishCallStarted(
                new CallStarted(
                        CallId.fromSessionId(sessionId), 0L, now, AudioFormat.PCM_16KHZ_MONO));
        return session;
    }

    @Override
    public void ingestAudioChunk(AudioChunk chunk) {
        Objects.requireNonNull(chunk, "chunk cannot be null");
        AudioFrameValidator.validate(chunk);

        CallSession session =
                sessionRegistry
                        .findById(chunk.sessionId())
                        .orElseThrow(() -> new CallSessionNotFoundException(chunk.sessionId()));

        session.acceptChunk(chunk);
        sessionRegistry.save(session);

        if (session.isBridged()) {
            operatorAudioBridgePort.relayCallerAudio(chunk);
        } else {
            audioFramePublisher.publishAudioChunk(chunk);
        }
    }

    @Override
    public void terminateSession(CallSessionId sessionId, DisconnectReason reason) {
        Objects.requireNonNull(sessionId, SESSION_ID_NULL_MSG);
        Objects.requireNonNull(reason, "reason cannot be null");

        CallSession session =
                sessionRegistry
                        .findById(sessionId)
                        .orElseThrow(() -> new CallSessionNotFoundException(sessionId));

        boolean alreadyTerminated = session.state() instanceof CallSessionState.Disconnected;
        Instant now = Instant.now();
        session.terminate(reason, now);
        sessionRegistry.save(session);
        operatorAudioBridgePort.closeBridge(sessionId);

        if (!alreadyTerminated) {
            long controlSeq = Math.max(1L, session.lastSequenceNumber() + 1L);
            callControlPublisherPort.publishCallTerminated(
                    new CallTerminated(
                            CallId.fromSessionId(sessionId), controlSeq, now, reason.name()));
        }
    }

    @Override
    public Optional<CallSession> getSession(CallSessionId sessionId) {
        Objects.requireNonNull(sessionId, SESSION_ID_NULL_MSG);
        return sessionRegistry.findById(sessionId);
    }

    @Override
    public void interruptPlayback(CallSessionId sessionId) {
        Objects.requireNonNull(sessionId, SESSION_ID_NULL_MSG);
        CallSession session =
                sessionRegistry
                        .findById(sessionId)
                        .orElseThrow(() -> new CallSessionNotFoundException(sessionId));

        if (!session.cancelClosingHandoffOnBargeIn() && !session.isAcceptingBotAudio()) {
            return;
        }

        audioPlaybackControlPort.interruptPlayback(sessionId);
    }
}
