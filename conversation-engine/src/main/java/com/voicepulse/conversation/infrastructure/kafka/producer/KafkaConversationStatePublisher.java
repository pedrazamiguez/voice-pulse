package com.voicepulse.conversation.infrastructure.kafka.producer;

import com.voicepulse.conversation.domain.event.CallStateTransitioned;
import com.voicepulse.conversation.domain.event.TranscriptTurnRecorded;
import com.voicepulse.conversation.domain.event.TurnCompleted;
import com.voicepulse.conversation.domain.model.ConversationTurn;
import com.voicepulse.conversation.domain.ports.outbound.ConversationStatePublisherPort;
import com.voicepulse.conversation.domain.statemachine.CallSessionState;
import com.voicepulse.conversation.infrastructure.kafka.config.KafkaTopicProperties;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.event.CallTelemetrySignal;
import com.voicepulse.shared.model.CallId;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

/**
 * Secondary outbound Kafka adapter implementing {@link ConversationStatePublisherPort}.
 *
 * <p>Maps pure domain state transitions and recorded transcript turns to {@link
 * CallTelemetrySignal} envelopes published on {@code telephony.calls.control} strictly partitioned
 * by {@code callId.toString()}. Operates fail-open so telemetry publishing faults never disrupt
 * real-time conversational processing.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaConversationStatePublisher implements ConversationStatePublisherPort {

    private final @NonNull KafkaTemplate<String, CallControlEnvelope> kafkaTemplate;
    private final @NonNull KafkaTopicProperties topicProperties;
    private final ConcurrentHashMap<CallId, AtomicLong> sequenceCounters =
            new ConcurrentHashMap<>();

    @Override
    public void publishStateTransition(CallStateTransitioned event) {
        Objects.requireNonNull(event, "event cannot be null");
        CallId callId = event.callId();
        long sequence = nextSequence(callId);
        String stateName = resolveStateName(event.newState());

        CallTelemetrySignal signal =
                CallTelemetrySignal.callState(callId, sequence, event.occurredAt(), stateName);
        dispatchFailOpen(signal);

        if (event.newState() instanceof CallSessionState.Terminated) {
            sequenceCounters.remove(callId);
        }
    }

    @Override
    public void publishTurnCompleted(TurnCompleted event) {
        Objects.requireNonNull(event, "event cannot be null");
        log.debug(
                "Turn completed: callId={}, turnNumber={}, state={}",
                event.callId(),
                event.turnNumber(),
                resolveStateName(event.currentState()));
    }

    @Override
    public void publishTranscriptTurn(TranscriptTurnRecorded event) {
        Objects.requireNonNull(event, "event cannot be null");
        CallId callId = event.callId();
        long sequence = nextSequence(callId);
        ConversationTurn turn = event.turn();

        CallTelemetrySignal signal =
                switch (turn.speaker()) {
                    case BOT ->
                            CallTelemetrySignal.botTranscript(
                                    callId, sequence, turn.timestamp(), turn.text());
                    case CALLER ->
                            CallTelemetrySignal.userTranscript(
                                    callId, sequence, turn.timestamp(), turn.text());
                };
        dispatchFailOpen(signal);
    }

    private long nextSequence(CallId callId) {
        return sequenceCounters
                .computeIfAbsent(callId, ignored -> new AtomicLong(0L))
                .getAndIncrement();
    }

    private void dispatchFailOpen(CallTelemetrySignal signal) {
        String topic = topicProperties.control().name();
        String key = signal.callId().toString();
        try {
            CompletableFuture<SendResult<String, CallControlEnvelope>> future =
                    kafkaTemplate.send(topic, key, signal);
            if (future != null) {
                future.whenComplete(
                        (result, ex) -> {
                            if (ex != null) {
                                log.warn(
                                        "Failed to publish CallTelemetrySignal asynchronously:"
                                                + " topic={}, callId={}, type={}, seq={}",
                                        topic,
                                        key,
                                        signal.telemetryType(),
                                        signal.sequenceNumber(),
                                        ex);
                            } else {
                                log.debug(
                                        "CallTelemetrySignal published: topic={}, callId={},"
                                                + " type={}, seq={}, partition={}, offset={}",
                                        topic,
                                        key,
                                        signal.telemetryType(),
                                        signal.sequenceNumber(),
                                        result.getRecordMetadata().partition(),
                                        result.getRecordMetadata().offset());
                            }
                        });
            }
        } catch (RuntimeException ex) {
            log.warn(
                    "Fail-open isolation for synchronous CallTelemetrySignal dispatch failure:"
                            + " topic={}, callId={}, type={}, seq={}",
                    topic,
                    key,
                    signal.telemetryType(),
                    signal.sequenceNumber(),
                    ex);
        }
    }

    private static String resolveStateName(CallSessionState state) {
        return switch (state) {
            case CallSessionState.Connected ignored -> "CONNECTED";
            case CallSessionState.Greeting ignored -> "GREETING";
            case CallSessionState.CollectingPassengerDetails ignored ->
                    "COLLECTING_PASSENGER_DETAILS";
            case CallSessionState.AwaitingBookingConfirmation ignored ->
                    "AWAITING_BOOKING_CONFIRMATION";
            case CallSessionState.DisruptionTriage ignored -> "DISRUPTION_TRIAGE";
            case CallSessionState.HandoffReady ignored -> "HANDOFF_READY";
            case CallSessionState.Transferred ignored -> "TRANSFERRED";
            case CallSessionState.Terminated ignored -> "TERMINATED";
        };
    }
}
