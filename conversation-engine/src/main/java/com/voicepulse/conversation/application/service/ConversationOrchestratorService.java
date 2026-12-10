package com.voicepulse.conversation.application.service;

import com.voicepulse.conversation.application.audio.OutboundAudioStreamingService;
import com.voicepulse.conversation.application.dialog.DisruptionTriageCoordinator;
import com.voicepulse.conversation.application.registry.BargeInGateRegistry;
import com.voicepulse.conversation.application.registry.ConversationSessionRegistry;
import com.voicepulse.conversation.application.registry.SpeechUtteranceBufferRegistry;
import com.voicepulse.conversation.domain.event.BargeInDetected;
import com.voicepulse.conversation.domain.event.CallStateTransitioned;
import com.voicepulse.conversation.domain.event.ConversationDomainEvent;
import com.voicepulse.conversation.domain.event.TranscriptTurnRecorded;
import com.voicepulse.conversation.domain.event.TurnCompleted;
import com.voicepulse.conversation.domain.exception.IllegalConversationStateException;
import com.voicepulse.conversation.domain.model.DialogTurnResult;
import com.voicepulse.conversation.domain.ports.inbound.ProcessAudioChunkUseCase;
import com.voicepulse.conversation.domain.ports.inbound.ProgressConversationUseCase;
import com.voicepulse.conversation.domain.ports.outbound.CallControlDispatcherPort;
import com.voicepulse.conversation.domain.ports.outbound.ConversationDialogProcessorPort;
import com.voicepulse.conversation.domain.ports.outbound.ConversationStatePublisherPort;
import com.voicepulse.conversation.domain.ports.outbound.SpeechToTextPort;
import com.voicepulse.conversation.domain.ports.outbound.SyntheticInferenceDelayPort;
import com.voicepulse.conversation.domain.statemachine.CallSessionState;
import com.voicepulse.conversation.domain.statemachine.ConversationSession;
import com.voicepulse.conversation.domain.vad.BargeInEvaluationResult;
import com.voicepulse.conversation.domain.vad.BargeInEvaluator;
import com.voicepulse.conversation.domain.vad.BufferedUtterance;
import com.voicepulse.conversation.domain.vad.TrailingSilenceEvaluator;
import com.voicepulse.conversation.domain.vad.TurnPhase;
import com.voicepulse.conversation.domain.vad.VadEvaluationResult;
import com.voicepulse.shared.event.BargeInInterrupt;
import com.voicepulse.shared.model.AudioChunk;
import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Driving application service orchestrating conversational telephony intelligence, VAD analysis,
 * finite state transitions, and mock LLM dialogue turns.
 *
 * <p>Implements {@link ProcessAudioChunkUseCase} and {@link ProgressConversationUseCase}, cleanly
 * superseding fallback no-op beans in the Spring context.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConversationOrchestratorService
        implements ProcessAudioChunkUseCase, ProgressConversationUseCase {

    private static final String INITIAL_GREETING_PROMPT =
            "Welcome to the Airline Disruption Hotline. To quickly assist you, please state your"
                    + " six-character booking reference or PNR.";
    private static final String SYNTHETIC_VAD_UTTERANCE = "synthetic vad turn";

    private final @NonNull ConversationSessionRegistry sessionRegistry;
    private final @NonNull SpeechUtteranceBufferRegistry utteranceBufferRegistry;
    private final @NonNull BargeInGateRegistry bargeInGateRegistry;
    private final @NonNull ConversationDialogProcessorPort dialogProcessor;
    private final @NonNull BargeInEvaluator bargeInEvaluator;
    private final @NonNull CallControlDispatcherPort callControlDispatcher;
    private final @NonNull ConversationStatePublisherPort statePublisher;
    private final @NonNull SyntheticInferenceDelayPort syntheticInferenceDelayPort;
    private final @NonNull SpeechToTextPort speechToTextPort;
    private final @NonNull ExecutorService sttVirtualThreadExecutor;
    private final @NonNull OutboundAudioStreamingService outboundAudioStreamingService;
    private final @NonNull DisruptionTriageCoordinator triageCoordinator;

    @Override
    public ConversationSession startConversation(CallId callId, Instant connectedAt) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(connectedAt, "connectedAt cannot be null");

        log.info("Starting conversation session: callId={}, connectedAt={}", callId, connectedAt);
        ConversationSession session = sessionRegistry.getOrCreate(callId, connectedAt);

        boolean greetedNow = false;
        if (session.state() instanceof CallSessionState.Connected) {
            long startNanos = System.nanoTime();
            session.greet(connectedAt);
            session.recordBotPrompt(INITIAL_GREETING_PROMPT, System.nanoTime() - startNanos);
            session.recordBotUtterance(INITIAL_GREETING_PROMPT, connectedAt);
            session.startBotTurn(connectedAt);
            greetedNow = true;
        }

        drainAndPublishEvents(session);
        if (greetedNow) {
            bargeInGateRegistry.reset(callId);
            outboundAudioStreamingService.streamResponseAsync(
                    callId, INITIAL_GREETING_PROMPT, connectedAt);
        }
        return session;
    }

    @Override
    public ConversationSession progressTurn(CallId callId, String utterance, Instant timestamp) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(utterance, "utterance cannot be null");
        Objects.requireNonNull(timestamp, "timestamp cannot be null");

        log.debug(
                "Progressing turn: callId={}, utterance={}, timestamp={}",
                callId,
                utterance,
                timestamp);

        ConversationSession session = sessionRegistry.getOrCreate(callId, timestamp);
        CallSessionState previousState = session.state();
        if (!utterance.isBlank()) {
            session.recordCallerUtterance(utterance, timestamp);
        }

        DialogTurnResult turnResult = dialogProcessor.processTurn(session, utterance, timestamp);
        session.recordBotPrompt(turnResult.responseText(), turnResult.executionDurationNanos());
        if (turnResult.responseText() != null && !turnResult.responseText().isBlank()) {
            session.recordBotUtterance(turnResult.responseText(), timestamp);
        }
        session.recordTurn(timestamp);

        CallSessionState resultingState = turnResult.targetState();
        boolean enteredHandoffReady =
                !(previousState instanceof CallSessionState.HandoffReady)
                        && resultingState instanceof CallSessionState.HandoffReady;
        boolean hasSpeakableResponse =
                turnResult.responseText() != null && !turnResult.responseText().isBlank();
        boolean shouldStreamBotSpeech =
                hasSpeakableResponse
                        && !(resultingState instanceof CallSessionState.Transferred)
                        && !(resultingState instanceof CallSessionState.Terminated);
        if (shouldStreamBotSpeech) {
            bargeInGateRegistry.reset(callId);
            session.startBotTurn(timestamp);
        }

        drainAndPublishEvents(session);
        if (enteredHandoffReady) {
            if (shouldStreamBotSpeech) {
                outboundAudioStreamingService.streamResponseAsync(
                        callId,
                        turnResult.responseText(),
                        timestamp,
                        () -> publishDeferredTicketIntent(callId, timestamp));
            } else {
                publishDeferredTicketIntent(callId, timestamp);
            }
        } else if (shouldStreamBotSpeech) {
            outboundAudioStreamingService.streamResponseAsync(
                    callId, turnResult.responseText(), timestamp);
        }
        return session;
    }

    @Override
    public void terminateConversation(CallId callId, String reason, Instant terminatedAt) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(reason, "reason cannot be null");
        Objects.requireNonNull(terminatedAt, "terminatedAt cannot be null");

        outboundAudioStreamingService.evictCall(callId);
        Optional<ConversationSession> existing = sessionRegistry.find(callId);
        if (existing.isEmpty()) {
            bargeInGateRegistry.remove(callId);
            utteranceBufferRegistry.remove(callId);
            log.debug(
                    "Ignoring terminateConversation for unknown or already evicted callId={}",
                    callId);
            return;
        }

        ConversationSession session = existing.get();
        session.terminate(reason, terminatedAt);
        drainAndPublishEvents(session);
        sessionRegistry.remove(callId);
        bargeInGateRegistry.remove(callId);
        utteranceBufferRegistry.remove(callId);
        log.info(
                "Terminated and evicted conversation session: callId={}, reason={}",
                callId,
                reason);
    }

    @Override
    public void transferToOperator(CallId callId, String operatorId, Instant transferredAt) {
        Objects.requireNonNull(callId, "callId cannot be null");
        Objects.requireNonNull(operatorId, "operatorId cannot be null");
        Objects.requireNonNull(transferredAt, "transferredAt cannot be null");

        Optional<ConversationSession> existing = sessionRegistry.find(callId);
        if (existing.isEmpty()
                || !(existing.get().state() instanceof CallSessionState.HandoffReady)) {
            log.debug(
                    "Ignoring transferToOperator for absent or non-HandoffReady session: callId={}",
                    callId);
            return;
        }
        ConversationSession session = existing.get();
        session.transferToOperator(operatorId, transferredAt);
        drainAndPublishEvents(session);
        log.info("Session transferred to operator: callId={}, operatorId={}", callId, operatorId);
    }

    @Override
    public Optional<ConversationSession> findSession(CallId callId) {
        Objects.requireNonNull(callId, "callId cannot be null");
        return sessionRegistry.find(callId);
    }

    @Override
    public void processAudioChunk(AudioChunk chunk) {
        Objects.requireNonNull(chunk, "chunk cannot be null");

        CallId callId = chunk.sessionId().toCallId();
        ConversationSession session = sessionRegistry.getOrCreate(callId, chunk.timestamp());

        if (session.isTerminated()) {
            bargeInGateRegistry.remove(callId);
            utteranceBufferRegistry.remove(callId);
            return;
        }

        // 1. Evaluate Barge-in if synthetic playback is active
        if (session.turnPhase() == TurnPhase.BOT_SPEAKING) {
            BargeInEvaluationResult bargeInResult =
                    bargeInEvaluator.evaluate(chunk.pcmData(), true);
            if (bargeInGateRegistry.evaluate(
                    callId, bargeInResult, session.state(), chunk.timestamp())) {
                log.info(
                        "Caller barge-in detected during bot turn: callId={}, seq={}, rms={}",
                        callId,
                        chunk.sequenceNumber(),
                        bargeInResult.rmsEnergy());

                outboundAudioStreamingService.cancelPlayback(callId);
                session.recordBargeIn(chunk.timestamp());
                bargeInGateRegistry.reset(callId);
                utteranceBufferRegistry.clear(callId);
                sessionRegistry.getOrCreateTrailingSilenceEvaluator(callId).reset();
                callControlDispatcher.dispatch(
                        new BargeInInterrupt(callId, chunk.sequenceNumber(), chunk.timestamp()));
                drainAndPublishEvents(session);
            }
            return;
        }

        // 2. Continuous VAD analysis, utterance buffering, & turn boundary detection
        TrailingSilenceEvaluator trailingSilenceEvaluator =
                sessionRegistry.getOrCreateTrailingSilenceEvaluator(callId);
        VadEvaluationResult vadResult = trailingSilenceEvaluator.evaluate(chunk.pcmData());
        utteranceBufferRegistry.recordFrame(callId, chunk.pcmData(), chunk.format(), vadResult);

        if (vadResult.turnBoundaryDetected()) {
            log.debug(
                    "VAD turn boundary detected: callId={}, silenceMs={}",
                    callId,
                    vadResult.contiguousSilenceMs());
            trailingSilenceEvaluator.reset();
            utteranceBufferRegistry
                    .drainUtterance(callId)
                    .ifPresent(utterance -> dispatchSttAsync(callId, utterance, chunk.timestamp()));
            if (syntheticInferenceDelayPort.shouldTriggerOnVadTurnBoundary()) {
                DialogTurnResult turnResult =
                        dialogProcessor.processTurn(
                                session, SYNTHETIC_VAD_UTTERANCE, chunk.timestamp());
                session.recordBotPrompt(
                        turnResult.responseText(), turnResult.executionDurationNanos());
                session.recordTurn(chunk.timestamp());
            }
        }

        drainAndPublishEvents(session);
    }

    private void dispatchSttAsync(
            CallId callId, BufferedUtterance utterance, Instant turnTimestamp) {
        CompletableFuture.runAsync(
                        () -> transcribeAndProgressTurn(callId, utterance, turnTimestamp),
                        sttVirtualThreadExecutor)
                .exceptionally(
                        ex -> {
                            log.warn("Asynchronous STT dispatch failed: callId={}", callId, ex);
                            return null;
                        });
    }

    private void transcribeAndProgressTurn(
            CallId callId, BufferedUtterance utterance, Instant turnTimestamp) {
        Optional<String> transcriptOpt;
        try {
            transcriptOpt =
                    speechToTextPort.transcribe(callId, utterance.pcmData(), utterance.format());
        } catch (RuntimeException ex) {
            log.warn("Speech-to-text transcription failed: callId={}", callId, ex);
            return;
        }

        if (transcriptOpt.isEmpty()) {
            return;
        }
        String transcript = transcriptOpt.get().trim();
        if (transcript.isBlank()) {
            return;
        }

        Optional<ConversationSession> activeSession = sessionRegistry.find(callId);
        if (activeSession.isEmpty() || activeSession.get().isTerminated()) {
            log.debug(
                    "Suppressing late STT transcript for inactive or terminated session: callId={}",
                    callId);
            return;
        }

        try {
            progressTurn(callId, transcript, Instant.now());
        } catch (IllegalConversationStateException ex) {
            log.debug(
                    "Suppressing late STT transcript after concurrent session termination:"
                            + " callId={}",
                    callId,
                    ex);
        }
    }

    private void publishDeferredTicketIntent(CallId callId, Instant timestamp) {
        Optional<ConversationSession> activeSession = sessionRegistry.find(callId);
        if (activeSession.isEmpty() || activeSession.get().isTerminated()) {
            log.debug(
                    "Suppressing deferred TicketFormFilledEvent for inactive or terminated"
                            + " session: callId={}",
                    callId);
            return;
        }
        try {
            triageCoordinator.publishTicketIntent(activeSession.get(), timestamp);
        } catch (IllegalConversationStateException ex) {
            log.debug(
                    "Skipping deferred TicketFormFilledEvent because session state changed:"
                            + " callId={}, reason={}",
                    callId,
                    ex.getMessage());
        }
    }

    private void drainAndPublishEvents(ConversationSession session) {
        List<ConversationDomainEvent> domainEvents = session.pollDomainEvents();
        for (ConversationDomainEvent event : domainEvents) {
            switch (event) {
                case CallStateTransitioned transitioned ->
                        statePublisher.publishStateTransition(transitioned);
                case TurnCompleted turnCompleted ->
                        statePublisher.publishTurnCompleted(turnCompleted);
                case TranscriptTurnRecorded transcriptTurn ->
                        statePublisher.publishTranscriptTurn(transcriptTurn);
                case BargeInDetected bargeIn ->
                        log.debug(
                                "Barge-in recorded for session: callId={}, at={}",
                                bargeIn.callId(),
                                bargeIn.occurredAt());
            }
        }
    }
}
