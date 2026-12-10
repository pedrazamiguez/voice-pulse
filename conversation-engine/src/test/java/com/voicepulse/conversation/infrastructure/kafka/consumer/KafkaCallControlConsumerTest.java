package com.voicepulse.conversation.infrastructure.kafka.consumer;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.voicepulse.conversation.domain.ports.inbound.ProgressConversationUseCase;
import com.voicepulse.conversation.infrastructure.kafka.sequence.MonotonicSequenceVerifier;
import com.voicepulse.conversation.infrastructure.kafka.worker.PinnedAudioWorkerPool;
import com.voicepulse.shared.event.BackpressureSignal;
import com.voicepulse.shared.event.BargeInInterrupt;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.event.CallStarted;
import com.voicepulse.shared.event.CallTerminated;
import com.voicepulse.shared.event.OperatorRerouteSignal;
import com.voicepulse.shared.model.AudioFormat;
import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("KafkaCallControlConsumer Unit Tests")
class KafkaCallControlConsumerTest {

    private static final String CONTROL_TOPIC = "telephony.calls.control";

    @Mock private PinnedAudioWorkerPool workerPool;
    @Mock private ProgressConversationUseCase progressConversationUseCase;
    @Mock private MonotonicSequenceVerifier sequenceVerifier;

    @InjectMocks private KafkaCallControlConsumer consumer;

    @Captor private ArgumentCaptor<Runnable> taskCaptor;

    @Test
    @DisplayName("CallStarted dispatches startConversation onto pinned worker for callId")
    void onCallControlRecord_callStarted_dispatchesStartConversation() {
        CallId callId = CallId.generate();
        Instant now = Instant.now();
        CallStarted started = new CallStarted(callId, 0L, now, AudioFormat.PCM_16KHZ_MONO);
        ConsumerRecord<String, CallControlEnvelope> record =
                new ConsumerRecord<>(CONTROL_TOPIC, 0, 0L, callId.toString(), started);

        consumer.onCallControlRecord(record);

        verify(workerPool).dispatch(eq(callId), taskCaptor.capture());
        taskCaptor.getValue().run();

        verify(progressConversationUseCase).startConversation(callId, now);
        verifyNoInteractions(sequenceVerifier);
    }

    @Test
    @DisplayName(
            "CallTerminated dispatches terminateConversation and evicts MonotonicSequenceVerifier")
    void onCallControlRecord_callTerminated_dispatchesTerminateAndEvictsSequence() {
        CallId callId = CallId.generate();
        Instant now = Instant.now();
        CallTerminated terminated = new CallTerminated(callId, 5L, now, "CLIENT_HANGUP");
        ConsumerRecord<String, CallControlEnvelope> record =
                new ConsumerRecord<>(CONTROL_TOPIC, 0, 1L, callId.toString(), terminated);

        consumer.onCallControlRecord(record);

        verify(workerPool).dispatch(eq(callId), taskCaptor.capture());
        taskCaptor.getValue().run();

        verify(progressConversationUseCase).terminateConversation(callId, "CLIENT_HANGUP", now);
        verify(sequenceVerifier).evict(callId);
    }

    @Test
    @DisplayName("Non-lifecycle control events and null records are safely ignored")
    void onCallControlRecord_nonLifecycleOrNull_ignored() {
        CallId callId = CallId.generate();
        Instant now = Instant.now();

        consumer.onCallControlRecord(null);
        consumer.onCallControlRecord(
                new ConsumerRecord<>(CONTROL_TOPIC, 0, 0L, callId.toString(), null));
        consumer.onCallControlRecord(
                new ConsumerRecord<>(
                        CONTROL_TOPIC,
                        0,
                        1L,
                        callId.toString(),
                        new BargeInInterrupt(callId, 1L, now)));
        consumer.onCallControlRecord(
                new ConsumerRecord<>(
                        CONTROL_TOPIC,
                        0,
                        2L,
                        callId.toString(),
                        new BackpressureSignal(callId, 2L, now, true, 85)));
        consumer.onCallControlRecord(
                new ConsumerRecord<>(
                        CONTROL_TOPIC,
                        0,
                        3L,
                        callId.toString(),
                        new OperatorRerouteSignal(
                                callId,
                                3L,
                                now,
                                "op-1",
                                "/ws/operators/op-1/calls/" + callId + "/audio")));

        verifyNoInteractions(progressConversationUseCase, sequenceVerifier);
    }

    @Test
    @DisplayName("OperatorRerouteSignal dispatches transferToOperator onto pinned worker")
    void onCallControlRecord_operatorReroute_dispatchesTransfer() {
        CallId callId = CallId.generate();
        Instant now = Instant.now();
        OperatorRerouteSignal reroute =
                new OperatorRerouteSignal(
                        callId, 3L, now, "op-1", "/ws/operators/op-1/calls/" + callId + "/audio");

        consumer.onCallControlRecord(
                new ConsumerRecord<>(CONTROL_TOPIC, 0, 3L, callId.toString(), reroute));

        verify(workerPool).dispatch(eq(callId), taskCaptor.capture());
        taskCaptor.getValue().run();
        verify(progressConversationUseCase).transferToOperator(callId, "op-1", now);
    }
}
