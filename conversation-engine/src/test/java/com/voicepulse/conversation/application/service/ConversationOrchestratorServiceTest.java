package com.voicepulse.conversation.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voicepulse.conversation.application.audio.OutboundAudioStreamingService;
import com.voicepulse.conversation.application.dialog.DisruptionTriageCoordinator;
import com.voicepulse.conversation.application.registry.BargeInGateRegistry;
import com.voicepulse.conversation.application.registry.ConversationSessionRegistry;
import com.voicepulse.conversation.application.registry.SpeechUtteranceBufferRegistry;
import com.voicepulse.conversation.domain.event.CallStateTransitioned;
import com.voicepulse.conversation.domain.event.TranscriptTurnRecorded;
import com.voicepulse.conversation.domain.event.TurnCompleted;
import com.voicepulse.conversation.domain.model.ConversationTurn;
import com.voicepulse.conversation.domain.model.DialogTurnResult;
import com.voicepulse.conversation.domain.model.TranscriptSpeaker;
import com.voicepulse.conversation.domain.ports.outbound.CallControlDispatcherPort;
import com.voicepulse.conversation.domain.ports.outbound.ConversationDialogProcessorPort;
import com.voicepulse.conversation.domain.ports.outbound.ConversationStatePublisherPort;
import com.voicepulse.conversation.domain.ports.outbound.SpeechToTextPort;
import com.voicepulse.conversation.domain.ports.outbound.SyntheticInferenceDelayPort;
import com.voicepulse.conversation.domain.statemachine.CallSessionState;
import com.voicepulse.conversation.domain.statemachine.ConversationSession;
import com.voicepulse.conversation.domain.vad.BargeInEvaluationResult;
import com.voicepulse.conversation.domain.vad.BargeInEvaluator;
import com.voicepulse.conversation.domain.vad.BargeInGateConfig;
import com.voicepulse.conversation.domain.vad.SpeechUtteranceBufferConfig;
import com.voicepulse.conversation.domain.vad.SyntheticAudioTestFactory;
import com.voicepulse.conversation.domain.vad.TrailingSilenceEvaluator;
import com.voicepulse.conversation.domain.vad.TurnPhase;
import com.voicepulse.shared.event.BargeInInterrupt;
import com.voicepulse.shared.model.AudioChunk;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("ConversationOrchestratorService Unit Tests")
class ConversationOrchestratorServiceTest {

    @Mock private ConversationDialogProcessorPort dialogProcessor;

    @Mock private BargeInEvaluator bargeInEvaluator;

    @Mock private CallControlDispatcherPort callControlDispatcher;

    @Mock private ConversationStatePublisherPort statePublisher;
    @Mock private SyntheticInferenceDelayPort syntheticInferenceDelayPort;
    @Mock private SpeechToTextPort speechToTextPort;
    @Mock private OutboundAudioStreamingService outboundAudioStreamingService;
    @Mock private DisruptionTriageCoordinator triageCoordinator;

    @Captor private ArgumentCaptor<CallStateTransitioned> transitionCaptor;

    @Captor private ArgumentCaptor<TurnCompleted> turnCompletedCaptor;

    @Captor private ArgumentCaptor<TranscriptTurnRecorded> transcriptTurnCaptor;

    @Captor private ArgumentCaptor<BargeInInterrupt> interruptCaptor;

    private ConversationSessionRegistry sessionRegistry;
    private SpeechUtteranceBufferRegistry utteranceBufferRegistry;
    private BargeInGateRegistry bargeInGateRegistry;
    private ExecutorService sttVirtualThreadExecutor;
    private ConversationOrchestratorService service;
    private CallId callId;
    private Instant now;

    @BeforeEach
    void setUp() {
        sessionRegistry = new ConversationSessionRegistry();
        utteranceBufferRegistry =
                new SpeechUtteranceBufferRegistry(SpeechUtteranceBufferConfig.defaultConfig());
        bargeInGateRegistry = new BargeInGateRegistry(BargeInGateConfig.defaultConfig());
        sttVirtualThreadExecutor = Executors.newVirtualThreadPerTaskExecutor();
        lenient()
                .when(speechToTextPort.transcribe(any(), any(), any()))
                .thenReturn(Optional.empty());
        service =
                new ConversationOrchestratorService(
                        sessionRegistry,
                        utteranceBufferRegistry,
                        bargeInGateRegistry,
                        dialogProcessor,
                        bargeInEvaluator,
                        callControlDispatcher,
                        statePublisher,
                        syntheticInferenceDelayPort,
                        speechToTextPort,
                        sttVirtualThreadExecutor,
                        outboundAudioStreamingService,
                        triageCoordinator);
        callId = CallId.generate();
        now = Instant.now();
    }

    @AfterEach
    void tearDown() {
        sttVirtualThreadExecutor.close();
    }

    @Test
    @DisplayName("startConversation initializes session in Greeting and publishes transition event")
    void startConversation_initializesAndPublishesGreeting() {
        ConversationSession session = service.startConversation(callId, now);

        assertThat(session.callId()).isEqualTo(callId);
        assertThat(session.state()).isInstanceOf(CallSessionState.Greeting.class);
        assertThat(session.turnPhase()).isEqualTo(TurnPhase.BOT_SPEAKING);
        assertThat(session.lastBotPrompt()).isPresent();
        assertThat(session.lastBotPrompt().get()).contains("Airline Disruption Hotline");

        verify(statePublisher).publishStateTransition(transitionCaptor.capture());
        CallStateTransitioned event = transitionCaptor.getValue();
        assertThat(event.callId()).isEqualTo(callId);
        assertThat(event.newState()).isInstanceOf(CallSessionState.Greeting.class);
        verify(statePublisher).publishTranscriptTurn(transcriptTurnCaptor.capture());
        assertThat(transcriptTurnCaptor.getValue().turn().speaker())
                .isEqualTo(TranscriptSpeaker.BOT);
        assertThat(transcriptTurnCaptor.getValue().turn().text())
                .contains("Airline Disruption Hotline");
        verify(outboundAudioStreamingService)
                .streamResponseAsync(
                        eq(callId), eq(session.lastBotPrompt().orElseThrow()), eq(now));
    }

    @Test
    @DisplayName(
            "progressTurn coordinates dialogue processor, records turn, and publishes domain"
                    + " events")
    void progressTurn_progressesDialogueAndPublishesEvents() {
        service.startConversation(callId, now);

        CallSessionState.CollectingPassengerDetails targetState =
                new CallSessionState.CollectingPassengerDetails(1);

        when(dialogProcessor.processTurn(any(ConversationSession.class), eq("A8F9X2"), eq(now)))
                .thenAnswer(
                        invocation -> {
                            ConversationSession s = invocation.getArgument(0);
                            assertThat(s.transcript())
                                    .extracting(ConversationTurn::speaker)
                                    .containsExactly(
                                            TranscriptSpeaker.BOT, TranscriptSpeaker.CALLER);
                            s.promptPassengerDetails(1);
                            return new DialogTurnResult(
                                    "Please confirm.", targetState, Optional.empty(), 500_000L);
                        });

        ConversationSession session = service.progressTurn(callId, "A8F9X2", now);

        assertThat(session.state()).isEqualTo(targetState);
        assertThat(session.turnCount()).isEqualTo(1);
        assertThat(session.lastBotPrompt()).contains("Please confirm.");
        assertThat(session.lastTurnLatencyNanos()).isEqualTo(500_000L);
        assertThat(session.transcript())
                .extracting(ConversationTurn::speaker)
                .containsExactly(
                        TranscriptSpeaker.BOT, TranscriptSpeaker.CALLER, TranscriptSpeaker.BOT);

        verify(statePublisher).publishTurnCompleted(turnCompletedCaptor.capture());
        TurnCompleted turnEvent = turnCompletedCaptor.getValue();
        assertThat(turnEvent.callId()).isEqualTo(callId);
        assertThat(turnEvent.turnNumber()).isEqualTo(1);
        verify(statePublisher, times(3)).publishTranscriptTurn(transcriptTurnCaptor.capture());
        assertThat(transcriptTurnCaptor.getAllValues())
                .extracting(e -> e.turn().speaker())
                .containsExactly(
                        TranscriptSpeaker.BOT, TranscriptSpeaker.CALLER, TranscriptSpeaker.BOT);
        verify(outboundAudioStreamingService)
                .streamResponseAsync(eq(callId), eq("Please confirm."), eq(now));
    }

    @Test
    @DisplayName("transferToOperator moves HandoffReady session to Transferred idempotently")
    void transferToOperator_handoffReady_transitionsToTransferredIdempotently() {
        ConversationSession session = service.startConversation(callId, now);
        session.promptPassengerDetails(1);
        session.awaitBookingConfirmation("A8F9X2", now);
        session.confirmBooking("A8F9X2", "Elena Vance", "SW-104", now);
        session.prepareHandoff("ticket-210", "DISRUPTION_SPECIALIST");

        service.transferToOperator(callId, "op-1", now);
        service.transferToOperator(callId, "op-1", now);

        assertThat(session.state()).isInstanceOf(CallSessionState.Transferred.class);
        assertThat(((CallSessionState.Transferred) session.state()).operatorId()).isEqualTo("op-1");
    }

    @Test
    @DisplayName("transferToOperator ignores unknown sessions")
    void transferToOperator_unknownSession_isIgnored() {
        service.transferToOperator(callId, "op-1", now);

        assertThat(service.findSession(callId)).isEmpty();
    }

    @Test
    @DisplayName(
            "progressTurn streams TTS prompt and marks BOT_SPEAKING when transitioning to"
                    + " HandoffReady")
    void progressTurn_handoffReadyWithPrompt_streamsBotSpeechAndPublishesEvents() {
        ConversationSession session = service.startConversation(callId, now);
        session.promptPassengerDetails(1);
        session.awaitBookingConfirmation("A8F9X2", now);
        session.confirmBooking("A8F9X2", "Elena Vance", "SW-104", now);
        session.pollDomainEvents();
        Mockito.clearInvocations(statePublisher, outboundAudioStreamingService);

        String confirmationPrompt =
                "Connecting you to an agent now for your rebooking on flight SW-104.";
        CallSessionState.HandoffReady handoffReady =
                new CallSessionState.HandoffReady("ticket-210", "DISRUPTION_SPECIALIST");

        when(dialogProcessor.processTurn(eq(session), eq("next available"), eq(now)))
                .thenAnswer(
                        invocation -> {
                            ConversationSession s = invocation.getArgument(0);
                            s.prepareHandoff("ticket-210", "DISRUPTION_SPECIALIST");
                            return new DialogTurnResult(
                                    confirmationPrompt, handoffReady, Optional.empty(), 350_000L);
                        });

        ConversationSession updated = service.progressTurn(callId, "next available", now);

        assertThat(updated.state()).isEqualTo(handoffReady);
        assertThat(updated.turnPhase()).isEqualTo(TurnPhase.BOT_SPEAKING);

        verify(statePublisher).publishStateTransition(transitionCaptor.capture());
        assertThat(transitionCaptor.getValue().newState()).isEqualTo(handoffReady);

        verify(statePublisher, times(2)).publishTranscriptTurn(transcriptTurnCaptor.capture());
        assertThat(transcriptTurnCaptor.getAllValues())
                .extracting(e -> e.turn().speaker(), e -> e.turn().text())
                .containsExactly(
                        Tuple.tuple(TranscriptSpeaker.CALLER, "next available"),
                        Tuple.tuple(TranscriptSpeaker.BOT, confirmationPrompt));

        verify(outboundAudioStreamingService)
                .streamResponseAsync(
                        eq(callId), eq(confirmationPrompt), eq(now), any(Runnable.class));
    }

    @Test
    @DisplayName(
            "progressTurn skips TTS streaming when resulting state is Transferred or Terminated")
    void progressTurn_transferredOrTerminated_doesNotStreamBotSpeech() {
        ConversationSession session = service.startConversation(callId, now);
        session.promptPassengerDetails(1);
        session.awaitBookingConfirmation("A8F9X2", now);
        session.confirmBooking("A8F9X2", "Elena Vance", "SW-104", now);
        session.prepareHandoff("ticket-210", "DISRUPTION_SPECIALIST");
        session.pollDomainEvents();
        Mockito.clearInvocations(outboundAudioStreamingService);

        CallSessionState.Transferred transferred = new CallSessionState.Transferred("op-210", now);
        when(dialogProcessor.processTurn(eq(session), eq("thanks"), eq(now)))
                .thenAnswer(
                        invocation -> {
                            ConversationSession s = invocation.getArgument(0);
                            s.transferToOperator("op-210", now);
                            return new DialogTurnResult(
                                    "Transferring now.", transferred, Optional.empty(), 200_000L);
                        });

        ConversationSession afterTransfer = service.progressTurn(callId, "thanks", now);
        assertThat(afterTransfer.turnPhase()).isEqualTo(TurnPhase.LISTENING);

        CallSessionState.Terminated terminated =
                new CallSessionState.Terminated("CALLER_GOODBYE", now);
        when(dialogProcessor.processTurn(eq(session), eq("bye"), eq(now)))
                .thenReturn(
                        new DialogTurnResult("Goodbye.", terminated, Optional.empty(), 150_000L));

        ConversationSession afterTerminated = service.progressTurn(callId, "bye", now);
        assertThat(afterTerminated.turnPhase()).isEqualTo(TurnPhase.LISTENING);

        verify(outboundAudioStreamingService, never()).streamResponseAsync(any(), any(), any());
    }

    @Test
    @DisplayName(
            "processAudioChunk detects sustained barge-in after greeting grace period and"
                    + " dispatches BargeInInterrupt")
    void processAudioChunk_botSpeakingAndSpeechDetected_dispatchesInterrupt() {
        ConversationSession session = service.startConversation(callId, now);
        assertThat(session.turnPhase()).isEqualTo(TurnPhase.BOT_SPEAKING);

        byte[] pcmData = new byte[640];
        when(bargeInEvaluator.evaluate(any(byte[].class), eq(true)))
                .thenReturn(BargeInEvaluationResult.triggered(2500.0, 0.95));

        Instant afterGrace = now.plusMillis(2500);
        for (long i = 0; i < 5; i++) {
            service.processAudioChunk(
                    new AudioChunk(
                            CallSessionId.fromCallId(callId),
                            10L + i,
                            afterGrace.plusMillis(i * 20),
                            pcmData,
                            AudioFormat.PCM_16KHZ_MONO));
        }

        assertThat(session.turnPhase()).isEqualTo(TurnPhase.LISTENING);
        InOrder inOrder = Mockito.inOrder(outboundAudioStreamingService, callControlDispatcher);
        inOrder.verify(outboundAudioStreamingService).cancelPlayback(callId);
        inOrder.verify(callControlDispatcher).dispatch(interruptCaptor.capture());
        BargeInInterrupt interrupt = interruptCaptor.getValue();
        assertThat(interrupt.callId()).isEqualTo(callId);
        assertThat(interrupt.sequenceNumber()).isEqualTo(14L);
    }

    @Test
    @DisplayName(
            "processAudioChunk suppresses early-greeting transients without cancelling playback or"
                    + " polluting SpeechUtteranceBuffer")
    void processAudioChunk_earlyGreetingTransients_suppressesBargeInAndUtteranceBuffering() {
        ConversationSession session = service.startConversation(callId, now);
        assertThat(session.state()).isInstanceOf(CallSessionState.Greeting.class);
        assertThat(session.turnPhase()).isEqualTo(TurnPhase.BOT_SPEAKING);

        byte[] speechFrame = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 1000);
        byte[] silenceFrame = SyntheticAudioTestFactory.generateSilenceFrame();
        when(bargeInEvaluator.evaluate(any(byte[].class), eq(true)))
                .thenReturn(BargeInEvaluationResult.triggered(700.0, 0.8))
                .thenReturn(BargeInEvaluationResult.triggered(700.0, 0.8))
                .thenReturn(BargeInEvaluationResult.triggered(700.0, 0.8))
                .thenReturn(BargeInEvaluationResult.triggered(700.0, 0.8))
                .thenReturn(BargeInEvaluationResult.triggered(700.0, 0.8))
                .thenReturn(BargeInEvaluationResult.triggered(700.0, 0.8))
                .thenReturn(BargeInEvaluationResult.none(0.0, 0.0));

        for (long i = 0; i < 6; i++) {
            service.processAudioChunk(
                    new AudioChunk(
                            CallSessionId.fromCallId(callId),
                            i,
                            now.plusMillis(700L + i * 20L),
                            speechFrame,
                            AudioFormat.PCM_16KHZ_MONO));
        }
        for (long i = 6; i < 31; i++) {
            service.processAudioChunk(
                    new AudioChunk(
                            CallSessionId.fromCallId(callId),
                            i,
                            now.plusMillis(700L + i * 20L),
                            silenceFrame,
                            AudioFormat.PCM_16KHZ_MONO));
        }

        assertThat(session.state()).isInstanceOf(CallSessionState.Greeting.class);
        assertThat(session.turnPhase()).isEqualTo(TurnPhase.BOT_SPEAKING);
        assertThat(utteranceBufferRegistry.activeBufferCount()).isZero();
        verify(outboundAudioStreamingService, never()).cancelPlayback(any());
        verify(callControlDispatcher, never()).dispatch(any());
        verify(speechToTextPort, never()).transcribe(any(), any(), any());
    }

    @Test
    @DisplayName(
            "processAudioChunk suppresses transient noise during non-greeting BOT_SPEAKING turn and"
                    + " confirms sustained 5-frame barge-in")
    void processAudioChunk_nonGreetingBotSpeaking_suppressesTransientAndConfirmsSustainedBargeIn() {
        ConversationSession session = service.startConversation(callId, now);
        session.promptPassengerDetails(1);
        session.startBotTurn(now.plusSeconds(3));
        byte[] pcmData = new byte[640];
        CallSessionId sessionId = CallSessionId.fromCallId(callId);

        when(bargeInEvaluator.evaluate(any(byte[].class), eq(true)))
                .thenReturn(
                        BargeInEvaluationResult.triggered(1200.0, 0.9),
                        BargeInEvaluationResult.triggered(1200.0, 0.9),
                        BargeInEvaluationResult.none(10.0, 0.0),
                        BargeInEvaluationResult.triggered(1500.0, 0.95),
                        BargeInEvaluationResult.triggered(1500.0, 0.95),
                        BargeInEvaluationResult.triggered(1500.0, 0.95),
                        BargeInEvaluationResult.triggered(1500.0, 0.95),
                        BargeInEvaluationResult.triggered(1500.0, 0.95));

        Instant t = now.plusSeconds(3);
        for (long seq = 0; seq < 3; seq++) {
            service.processAudioChunk(
                    new AudioChunk(
                            sessionId,
                            seq,
                            t.plusMillis(seq * 20L),
                            pcmData,
                            AudioFormat.PCM_16KHZ_MONO));
        }

        assertThat(session.turnPhase()).isEqualTo(TurnPhase.BOT_SPEAKING);
        assertThat(utteranceBufferRegistry.activeBufferCount()).isZero();
        verify(outboundAudioStreamingService, never()).cancelPlayback(any());
        verify(callControlDispatcher, never()).dispatch(any());

        for (long seq = 3; seq < 8; seq++) {
            service.processAudioChunk(
                    new AudioChunk(
                            sessionId,
                            seq,
                            t.plusMillis(seq * 20L),
                            pcmData,
                            AudioFormat.PCM_16KHZ_MONO));
        }

        assertThat(session.turnPhase()).isEqualTo(TurnPhase.LISTENING);
        verify(outboundAudioStreamingService).cancelPlayback(callId);
        verify(callControlDispatcher).dispatch(interruptCaptor.capture());
        assertThat(interruptCaptor.getValue().sequenceNumber()).isEqualTo(7L);
        assertThat(bargeInGateRegistry.consecutiveSpeechFrames(callId)).isZero();
    }

    @Test
    @DisplayName("processAudioChunk does not trigger barge-in when turn phase is LISTENING")
    void processAudioChunk_listeningPhase_doesNotTriggerBargeIn() {
        ConversationSession session = sessionRegistry.getOrCreate(callId, now);
        // Default turnPhase is LISTENING

        byte[] pcmData = new byte[640];
        AudioChunk chunk =
                new AudioChunk(
                        CallSessionId.fromCallId(callId),
                        1L,
                        now,
                        pcmData,
                        AudioFormat.PCM_16KHZ_MONO);

        service.processAudioChunk(chunk);

        verify(bargeInEvaluator, never()).evaluate(any(byte[].class), eq(true));
        verify(callControlDispatcher, never()).dispatch(any());
    }

    @Test
    @DisplayName(
            "processAudioChunk detects 500ms trailing silence turn boundary and resets evaluator")
    void processAudioChunk_trailingSilenceReached_incrementsTurnCountAndResetsEvaluator() {
        sessionRegistry.getOrCreate(callId, now);
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        byte[] speechFrame = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 8000);
        byte[] silenceFrame = SyntheticAudioTestFactory.generateSilenceFrame();

        for (long seq = 0; seq < 3; seq++) {
            service.processAudioChunk(
                    new AudioChunk(
                            sessionId,
                            seq,
                            now.plusMillis(seq * 20),
                            speechFrame,
                            AudioFormat.PCM_16KHZ_MONO));
        }

        for (long seq = 3; seq < 28; seq++) {
            service.processAudioChunk(
                    new AudioChunk(
                            sessionId,
                            seq,
                            now.plusMillis(seq * 20),
                            silenceFrame,
                            AudioFormat.PCM_16KHZ_MONO));
        }

        TrailingSilenceEvaluator evaluator =
                sessionRegistry.getOrCreateTrailingSilenceEvaluator(callId);
        assertThat(evaluator.completedTurnCount()).isEqualTo(1);
        assertThat(evaluator.isTurnComplete()).isFalse();
        await().atMost(Duration.ofSeconds(2))
                .untilAsserted(
                        () ->
                                verify(speechToTextPort)
                                        .transcribe(
                                                eq(callId),
                                                any(byte[].class),
                                                eq(AudioFormat.PCM_16KHZ_MONO)));
        verify(dialogProcessor, never()).processTurn(any(), any(), any());
    }

    @Test
    @DisplayName(
            "processAudioChunk flushes buffered utterance to SpeechToTextPort on a Virtual Thread"
                    + " and progresses turn")
    void
            processAudioChunk_turnBoundaryWithTranscript_transcribesOnVirtualThreadAndProgressesTurn() {
        ConversationSession session = sessionRegistry.getOrCreate(callId, now);
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        byte[] speechFrame = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 8000);
        byte[] silenceFrame = SyntheticAudioTestFactory.generateSilenceFrame();

        AtomicBoolean executedOnVirtualThread = new AtomicBoolean(false);
        when(speechToTextPort.transcribe(
                        eq(callId), any(byte[].class), eq(AudioFormat.PCM_16KHZ_MONO)))
                .thenAnswer(
                        invocation -> {
                            executedOnVirtualThread.set(Thread.currentThread().isVirtual());
                            byte[] pcm = invocation.getArgument(1);
                            assertThat(pcm).hasSize(3 * 640);
                            return Optional.of("A8F9X2");
                        });

        when(dialogProcessor.processTurn(eq(session), eq("A8F9X2"), any()))
                .thenReturn(
                        new DialogTurnResult(
                                "I heard Alpha-8-Foxtrot-9-Xray-2. Is that correct?",
                                new CallSessionState.AwaitingBookingConfirmation("A8F9X2", now),
                                Optional.empty(),
                                500_000L));

        streamSpeechAndSilence(sessionId, 0L, 3, 25, speechFrame, silenceFrame);

        await().atMost(Duration.ofSeconds(2))
                .untilAsserted(
                        () -> {
                            assertThat(executedOnVirtualThread).isTrue();
                            verify(dialogProcessor).processTurn(eq(session), eq("A8F9X2"), any());
                            assertThat(session.turnCount()).isEqualTo(1);
                        });
    }

    @Test
    @DisplayName(
            "processAudioChunk ignores blank transcripts and STT runtime exceptions without"
                    + " crashing")
    void processAudioChunk_blankOrFailingStt_doesNotInvokeDialogProcessor() {
        sessionRegistry.getOrCreate(callId, now);
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        byte[] speechFrame = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 8000);
        byte[] silenceFrame = SyntheticAudioTestFactory.generateSilenceFrame();

        when(speechToTextPort.transcribe(eq(callId), any(), any()))
                .thenReturn(Optional.of("   "))
                .thenThrow(new IllegalStateException("STT timeout"));

        streamSpeechAndSilence(sessionId, 0L, 3, 25, speechFrame, silenceFrame);
        streamSpeechAndSilence(sessionId, 28L, 3, 25, speechFrame, silenceFrame);

        await().atMost(Duration.ofSeconds(2))
                .untilAsserted(
                        () ->
                                verify(speechToTextPort, times(2))
                                        .transcribe(eq(callId), any(), any()));
        verify(dialogProcessor, never()).processTurn(any(), any(), any());
    }

    @Test
    @DisplayName(
            "BargeInDetected clears utterance buffer and resets TrailingSilenceEvaluator so"
                    + " pre-barge-in audio never leaks")
    void processAudioChunk_bargeIn_clearsUtteranceBufferAndResetsEvaluator() {
        ConversationSession session = sessionRegistry.getOrCreate(callId, now);
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        byte[] speechFrame = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 8000);
        byte[] silenceFrame = SyntheticAudioTestFactory.generateSilenceFrame();

        // Accumulate pre-barge-in speech while LISTENING
        for (long seq = 0; seq < 3; seq++) {
            service.processAudioChunk(
                    new AudioChunk(
                            sessionId,
                            seq,
                            now.plusMillis(seq * 20),
                            speechFrame,
                            AudioFormat.PCM_16KHZ_MONO));
        }
        assertThat(utteranceBufferRegistry.activeBufferCount()).isEqualTo(1);

        // Bot starts speaking and caller barges in with 5 consecutive speech frames
        session.startBotTurn(now.plusMillis(100));
        when(bargeInEvaluator.evaluate(any(byte[].class), eq(true)))
                .thenReturn(BargeInEvaluationResult.triggered(3000.0, 0.95));

        for (long seq = 3; seq < 8; seq++) {
            service.processAudioChunk(
                    new AudioChunk(
                            sessionId,
                            seq,
                            now.plusMillis(120 + (seq - 3) * 20),
                            speechFrame,
                            AudioFormat.PCM_16KHZ_MONO));
        }

        assertThat(utteranceBufferRegistry.drainUtterance(callId)).isEmpty();
        assertThat(sessionRegistry.getOrCreateTrailingSilenceEvaluator(callId).isTurnComplete())
                .isFalse();

        // Trailing silence alone after barge-in must not emit stale pre-barge-in audio
        for (long seq = 8; seq < 33; seq++) {
            service.processAudioChunk(
                    new AudioChunk(
                            sessionId,
                            seq,
                            now.plusMillis(220 + (seq - 8) * 20),
                            silenceFrame,
                            AudioFormat.PCM_16KHZ_MONO));
        }
        verify(speechToTextPort, never()).transcribe(any(), any(), any());
    }

    @Test
    @DisplayName(
            "terminateConversation evicts utterance buffer and suppresses late STT transcript"
                    + " resurrection")
    void terminateConversation_suppressesLateSttTranscript() throws InterruptedException {
        sessionRegistry.getOrCreate(callId, now);
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        byte[] speechFrame = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 8000);
        byte[] silenceFrame = SyntheticAudioTestFactory.generateSilenceFrame();

        CountDownLatch sttStarted = new CountDownLatch(1);
        CountDownLatch allowSttReturn = new CountDownLatch(1);
        when(speechToTextPort.transcribe(eq(callId), any(), any()))
                .thenAnswer(
                        invocation -> {
                            sttStarted.countDown();
                            assertThat(allowSttReturn.await(2, TimeUnit.SECONDS)).isTrue();
                            return Optional.of("Late transcript");
                        });

        streamSpeechAndSilence(sessionId, 0L, 3, 25, speechFrame, silenceFrame);
        assertThat(sttStarted.await(2, TimeUnit.SECONDS)).isTrue();

        service.terminateConversation(callId, "CLIENT_HANGUP", now.plusSeconds(5));
        assertThat(utteranceBufferRegistry.activeBufferCount()).isZero();

        allowSttReturn.countDown();
        await().during(Duration.ofMillis(150))
                .atMost(Duration.ofSeconds(1))
                .untilAsserted(() -> assertThat(service.findSession(callId)).isEmpty());

        verify(dialogProcessor, never()).processTurn(any(), any(), any());
    }

    private void streamSpeechAndSilence(
            CallSessionId sessionId,
            long startSeq,
            int speechFrames,
            int silenceFrames,
            byte[] speechFrame,
            byte[] silenceFrame) {
        long seq = startSeq;
        for (int i = 0; i < speechFrames; i++) {
            service.processAudioChunk(
                    new AudioChunk(
                            sessionId,
                            seq,
                            now.plusMillis(seq * 20),
                            speechFrame,
                            AudioFormat.PCM_16KHZ_MONO));
            seq++;
        }
        for (int i = 0; i < silenceFrames; i++) {
            service.processAudioChunk(
                    new AudioChunk(
                            sessionId,
                            seq,
                            now.plusMillis(seq * 20),
                            silenceFrame,
                            AudioFormat.PCM_16KHZ_MONO));
            seq++;
        }
    }

    @Test
    @DisplayName(
            "processAudioChunk triggers dialogProcessor.processTurn on VAD turn boundary when"
                    + " shouldTriggerOnVadTurnBoundary is true")
    void processAudioChunk_vadTurnBoundaryWithSyntheticTrigger_invokesDialogProcessor() {
        ConversationSession session = sessionRegistry.getOrCreate(callId, now);
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        byte[] speechFrame = SyntheticAudioTestFactory.generateSpeechBurstFrame((short) 8000);
        byte[] silenceFrame = SyntheticAudioTestFactory.generateSilenceFrame();

        when(syntheticInferenceDelayPort.shouldTriggerOnVadTurnBoundary()).thenReturn(true);
        when(dialogProcessor.processTurn(any(), any(), any()))
                .thenReturn(
                        new DialogTurnResult(
                                "Welcome",
                                new CallSessionState.Greeting(now),
                                Optional.empty(),
                                1_000L));

        for (long seq = 0; seq < 3; seq++) {
            service.processAudioChunk(
                    new AudioChunk(
                            sessionId,
                            seq,
                            now.plusMillis(seq * 20),
                            speechFrame,
                            AudioFormat.PCM_16KHZ_MONO));
        }

        for (long seq = 3; seq < 28; seq++) {
            service.processAudioChunk(
                    new AudioChunk(
                            sessionId,
                            seq,
                            now.plusMillis(seq * 20),
                            silenceFrame,
                            AudioFormat.PCM_16KHZ_MONO));
        }

        verify(dialogProcessor).processTurn(eq(session), any(), any());
    }

    @Test
    @DisplayName("findSession retrieves active session from registry")
    void findSession_returnsSession() {
        assertThat(service.findSession(callId)).isEmpty();

        service.startConversation(callId, now);

        assertThat(service.findSession(callId)).isPresent();
        assertThat(service.findSession(callId).get().callId()).isEqualTo(callId);
    }

    @Test
    @DisplayName(
            "terminateConversation terminates session, publishes Terminated transition, and"
                    + " evicts session and evaluator")
    void terminateConversation_terminatesPublishesAndEvicts() {
        service.startConversation(callId, now);
        sessionRegistry.getOrCreateTrailingSilenceEvaluator(callId);
        assertThat(sessionRegistry.activeSessionCount()).isEqualTo(1);

        Instant terminatedAt = now.plusSeconds(10);
        service.terminateConversation(callId, "CLIENT_HANGUP", terminatedAt);

        assertThat(service.findSession(callId)).isEmpty();
        assertThat(sessionRegistry.activeSessionCount()).isZero();
        assertThat(bargeInGateRegistry.activeGateCount()).isZero();
        verify(outboundAudioStreamingService).evictCall(callId);
        verify(statePublisher, times(2)).publishStateTransition(transitionCaptor.capture());
        CallStateTransitioned lastTransition = transitionCaptor.getValue();
        assertThat(lastTransition.newState()).isInstanceOf(CallSessionState.Terminated.class);
        CallSessionState.Terminated terminated =
                (CallSessionState.Terminated) lastTransition.newState();
        assertThat(terminated.reason()).isEqualTo("CLIENT_HANGUP");
    }

    @Test
    @DisplayName("terminateConversation safely ignores unknown callId")
    void terminateConversation_unknownCallId_isNoOp() {
        service.terminateConversation(callId, "CLIENT_HANGUP", now);

        verify(statePublisher, never()).publishStateTransition(any());
    }

    @Test
    @DisplayName("Throws NullPointerException on null parameters")
    void methods_throwOnNullParameters() {
        assertThatThrownBy(() -> service.startConversation(null, now))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("callId");

        assertThatThrownBy(() -> service.startConversation(callId, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("connectedAt");

        assertThatThrownBy(() -> service.progressTurn(null, "hello", now))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("callId");

        assertThatThrownBy(() -> service.progressTurn(callId, null, now))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("utterance");

        assertThatThrownBy(() -> service.progressTurn(callId, "hello", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("timestamp");

        assertThatThrownBy(() -> service.findSession(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("callId");

        assertThatThrownBy(() -> service.processAudioChunk(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("chunk");

        assertThatThrownBy(() -> service.terminateConversation(null, "CLIENT_HANGUP", now))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("callId");

        assertThatThrownBy(() -> service.terminateConversation(callId, null, now))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("reason");

        assertThatThrownBy(() -> service.terminateConversation(callId, "CLIENT_HANGUP", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("terminatedAt");
    }

    @Test
    @DisplayName(
            "progressTurn entering HandoffReady defers publishTicketIntent until"
                    + " streamResponseAsync invokes onPlaybackComplete")
    void progressTurn_enteringHandoffReady_defersTicketIntentUntilPlaybackCompletes() {
        ConversationSession session = service.startConversation(callId, now);
        session.promptPassengerDetails(1);
        session.awaitBookingConfirmation("A8F9X2", now);
        session.confirmBooking("A8F9X2", "Andres", "SW-104", now);

        CallSessionState.HandoffReady handoffReady =
                new CallSessionState.HandoffReady("ticket-1", "DISRUPTION_DESK_GOLD");
        when(dialogProcessor.processTurn(
                        any(ConversationSession.class), eq("hotel please"), eq(now)))
                .thenAnswer(
                        invocation -> {
                            ConversationSession s = invocation.getArgument(0);
                            s.prepareHandoff("ticket-1", "DISRUPTION_DESK_GOLD");
                            return new DialogTurnResult(
                                    "Transferring you now.", handoffReady, Optional.empty(), 100L);
                        });

        ArgumentCaptor<Runnable> callbackCaptor = ArgumentCaptor.forClass(Runnable.class);
        service.progressTurn(callId, "hotel please", now);

        verify(triageCoordinator, never()).publishTicketIntent(any(), any());
        verify(outboundAudioStreamingService)
                .streamResponseAsync(
                        eq(callId), eq("Transferring you now."), eq(now), callbackCaptor.capture());

        callbackCaptor.getValue().run();
        verify(triageCoordinator).publishTicketIntent(session, now);
    }

    @Test
    @DisplayName(
            "progressTurn entering HandoffReady suppresses deferred publishTicketIntent when"
                    + " session is terminated before playback completion")
    void progressTurn_enteringHandoffReady_suppressesTicketIntentWhenTerminated() {
        ConversationSession session = service.startConversation(callId, now);
        session.promptPassengerDetails(1);
        session.awaitBookingConfirmation("A8F9X2", now);
        session.confirmBooking("A8F9X2", "Andres", "SW-104", now);

        CallSessionState.HandoffReady handoffReady =
                new CallSessionState.HandoffReady("ticket-2", "DISRUPTION_DESK_GOLD");
        when(dialogProcessor.processTurn(
                        any(ConversationSession.class), eq("hotel please"), eq(now)))
                .thenAnswer(
                        invocation -> {
                            ConversationSession s = invocation.getArgument(0);
                            s.prepareHandoff("ticket-2", "DISRUPTION_DESK_GOLD");
                            return new DialogTurnResult(
                                    "Transferring you now.", handoffReady, Optional.empty(), 100L);
                        });

        ArgumentCaptor<Runnable> callbackCaptor = ArgumentCaptor.forClass(Runnable.class);
        service.progressTurn(callId, "hotel please", now);
        verify(outboundAudioStreamingService)
                .streamResponseAsync(
                        eq(callId), eq("Transferring you now."), eq(now), callbackCaptor.capture());

        service.terminateConversation(callId, "CLIENT_HANGUP", now.plusSeconds(1));
        callbackCaptor.getValue().run();

        verify(triageCoordinator, never()).publishTicketIntent(any(), any());
    }

    @Test
    @DisplayName(
            "progressTurn entering HandoffReady publishes ticket intent immediately fail-open when"
                    + " response text is blank")
    void progressTurn_enteringHandoffReadyWithBlankResponse_publishesImmediatelyFailOpen() {
        ConversationSession session = service.startConversation(callId, now);
        session.promptPassengerDetails(1);
        session.awaitBookingConfirmation("A8F9X2", now);
        session.confirmBooking("A8F9X2", "Andres", "SW-104", now);

        CallSessionState.HandoffReady handoffReady =
                new CallSessionState.HandoffReady("ticket-3", "DISRUPTION_DESK_GOLD");
        when(dialogProcessor.processTurn(
                        any(ConversationSession.class), eq("hotel please"), eq(now)))
                .thenAnswer(
                        invocation -> {
                            ConversationSession s = invocation.getArgument(0);
                            s.prepareHandoff("ticket-3", "DISRUPTION_DESK_GOLD");
                            return new DialogTurnResult(
                                    "   ", handoffReady, Optional.empty(), 100L);
                        });

        service.progressTurn(callId, "hotel please", now);

        verify(outboundAudioStreamingService, never())
                .streamResponseAsync(any(), any(), any(), any());
        verify(triageCoordinator).publishTicketIntent(session, now);
    }
}
