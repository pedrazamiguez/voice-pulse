package com.voicepulse.conversation.infrastructure.kafka.producer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voicepulse.conversation.domain.event.CallStateTransitioned;
import com.voicepulse.conversation.domain.event.TranscriptTurnRecorded;
import com.voicepulse.conversation.domain.event.TurnCompleted;
import com.voicepulse.conversation.domain.model.ConversationTurn;
import com.voicepulse.conversation.domain.model.TranscriptSpeaker;
import com.voicepulse.conversation.domain.statemachine.CallSessionState;
import com.voicepulse.conversation.infrastructure.kafka.config.KafkaTopicProperties;
import com.voicepulse.conversation.infrastructure.kafka.config.KafkaTopicSpec;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.event.CallTelemetrySignal;
import com.voicepulse.shared.event.CallTelemetryType;
import com.voicepulse.shared.model.CallId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

@ExtendWith(MockitoExtension.class)
@DisplayName("KafkaConversationStatePublisher Unit Tests")
class KafkaConversationStatePublisherTest {

    private static final String CONTROL_TOPIC = "telephony.calls.control";
    private static final Instant T0 = Instant.parse("2026-12-06T16:57:00Z");

    @Mock private KafkaTemplate<String, CallControlEnvelope> kafkaTemplate;

    @Captor private ArgumentCaptor<CallControlEnvelope> envelopeCaptor;

    private KafkaConversationStatePublisher publisher;

    @BeforeEach
    void setUp() {
        KafkaTopicProperties topicProperties =
                new KafkaTopicProperties(
                        new KafkaTopicSpec(
                                "telephony.calls.raw", 12, (short) 1, Duration.ofHours(1), null),
                        new KafkaTopicSpec(CONTROL_TOPIC, 12, (short) 1, Duration.ofHours(1), null),
                        new KafkaTopicSpec(
                                "telephony.calls.outbound",
                                12,
                                (short) 1,
                                Duration.ofHours(1),
                                null),
                        new KafkaTopicSpec(
                                "telephony.tickets.intent",
                                6,
                                (short) 1,
                                Duration.ofHours(1),
                                null),
                        new KafkaTopicSpec(
                                "telephony.calls.dlq", 3, (short) 1, Duration.ofHours(1), null));
        publisher = new KafkaConversationStatePublisher(kafkaTemplate, topicProperties);
    }

    @Test
    @DisplayName(
            "publishes CallStateTransitioned and TranscriptTurnRecorded keyed by callId with"
                    + " monotonic sequences")
    void publishesStateTransitionAndTranscriptTurnsKeyedByCallId() {
        CallId callId = CallId.generate();
        CompletableFuture<SendResult<String, CallControlEnvelope>> completed =
                CompletableFuture.completedFuture(
                        new SendResult<>(
                                null,
                                new RecordMetadata(
                                        new TopicPartition(CONTROL_TOPIC, 0), 0L, 0, 0L, 0, 0)));
        when(kafkaTemplate.send(eq(CONTROL_TOPIC), eq(callId.toString()), any()))
                .thenReturn(completed);

        publisher.publishStateTransition(
                new CallStateTransitioned(
                        callId,
                        new CallSessionState.Connected(T0),
                        new CallSessionState.Greeting(T0),
                        T0));
        publisher.publishTranscriptTurn(
                new TranscriptTurnRecorded(
                        callId, new ConversationTurn(TranscriptSpeaker.BOT, "Welcome!", T0), T0));
        publisher.publishTranscriptTurn(
                new TranscriptTurnRecorded(
                        callId,
                        new ConversationTurn(
                                TranscriptSpeaker.CALLER, "Alpha 8 Foxtrot 9 Xray 2", T0),
                        T0));
        publisher.publishTurnCompleted(
                new TurnCompleted(callId, 1, new CallSessionState.Greeting(T0), T0));

        verify(kafkaTemplate, times(3))
                .send(eq(CONTROL_TOPIC), eq(callId.toString()), envelopeCaptor.capture());

        List<CallControlEnvelope> published = envelopeCaptor.getAllValues();
        assertThat(published).hasSize(3);

        CallTelemetrySignal stateSignal = (CallTelemetrySignal) published.get(0);
        assertThat(stateSignal.telemetryType()).isEqualTo(CallTelemetryType.CALL_STATE);
        assertThat(stateSignal.state()).isEqualTo("GREETING");
        assertThat(stateSignal.sequenceNumber()).isZero();

        CallTelemetrySignal botSignal = (CallTelemetrySignal) published.get(1);
        assertThat(botSignal.telemetryType()).isEqualTo(CallTelemetryType.BOT_TRANSCRIPT);
        assertThat(botSignal.speaker()).isEqualTo("BOT");
        assertThat(botSignal.text()).isEqualTo("Welcome!");
        assertThat(botSignal.sequenceNumber()).isEqualTo(1L);

        CallTelemetrySignal userSignal = (CallTelemetrySignal) published.get(2);
        assertThat(userSignal.telemetryType()).isEqualTo(CallTelemetryType.USER_TRANSCRIPT);
        assertThat(userSignal.speaker()).isEqualTo("CALLER");
        assertThat(userSignal.text()).isEqualTo("Alpha 8 Foxtrot 9 Xray 2");
        assertThat(userSignal.sequenceNumber()).isEqualTo(2L);
    }

    @Test
    @DisplayName("evicts per-call sequence counter upon Terminated state transition")
    void evictsSequenceCounterOnTerminated() {
        CallId callId = CallId.generate();
        when(kafkaTemplate.send(anyString(), anyString(), any()))
                .thenReturn(new CompletableFuture<>());

        publisher.publishStateTransition(
                new CallStateTransitioned(
                        callId,
                        new CallSessionState.Connected(T0),
                        new CallSessionState.Greeting(T0),
                        T0));
        publisher.publishStateTransition(
                new CallStateTransitioned(
                        callId,
                        new CallSessionState.Greeting(T0),
                        new CallSessionState.Terminated("HANGUP", T0),
                        T0));
        publisher.publishStateTransition(
                new CallStateTransitioned(
                        callId,
                        new CallSessionState.Connected(T0),
                        new CallSessionState.Greeting(T0),
                        T0));

        verify(kafkaTemplate, times(3))
                .send(eq(CONTROL_TOPIC), eq(callId.toString()), envelopeCaptor.capture());

        List<CallControlEnvelope> published = envelopeCaptor.getAllValues();
        assertThat(published.get(0).sequenceNumber()).isZero();
        assertThat(published.get(1).sequenceNumber()).isEqualTo(1L);
        assertThat(published.get(2).sequenceNumber()).isZero();
    }

    @Test
    @DisplayName("isolates synchronous and asynchronous Kafka send failures fail-open")
    void isolatesKafkaSendFailuresFailOpen() {
        CallId callId = CallId.generate();
        CompletableFuture<SendResult<String, CallControlEnvelope>> failedFuture =
                CompletableFuture.failedFuture(new RuntimeException("Broker unavailable"));
        when(kafkaTemplate.send(anyString(), anyString(), any()))
                .thenReturn(failedFuture)
                .thenThrow(new IllegalStateException("Producer closed"));

        assertThatCode(
                        () ->
                                publisher.publishTranscriptTurn(
                                        new TranscriptTurnRecorded(
                                                callId,
                                                new ConversationTurn(
                                                        TranscriptSpeaker.BOT, "Hello", T0),
                                                T0)))
                .doesNotThrowAnyException();

        assertThatCode(
                        () ->
                                publisher.publishStateTransition(
                                        new CallStateTransitioned(
                                                callId,
                                                new CallSessionState.Connected(T0),
                                                new CallSessionState.Greeting(T0),
                                                T0)))
                .doesNotThrowAnyException();
    }
}
