package com.voicepulse.gateway.infrastructure.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.voicepulse.gateway.domain.exception.CallSessionNotFoundException;
import com.voicepulse.gateway.domain.model.DisconnectReason;
import com.voicepulse.gateway.domain.ports.inbound.ApplyBackpressureUseCase;
import com.voicepulse.gateway.domain.ports.inbound.BridgeOperatorAudioUseCase;
import com.voicepulse.gateway.domain.ports.inbound.DeliverCallerTelemetryUseCase;
import com.voicepulse.gateway.domain.ports.inbound.InterruptPlaybackUseCase;
import com.voicepulse.gateway.domain.ports.inbound.ManageCallSessionUseCase;
import com.voicepulse.shared.event.BackpressureSignal;
import com.voicepulse.shared.event.BargeInInterrupt;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.event.CallTelemetrySignal;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Instant;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("CallControlSignalingConsumer Unit Tests")
class CallControlSignalingConsumerTest {

    private static final String TOPIC = "telephony.calls.control";

    @Mock private InterruptPlaybackUseCase interruptPlaybackUseCase;

    @Mock private BridgeOperatorAudioUseCase bridgeOperatorAudioUseCase;

    @Mock private ApplyBackpressureUseCase applyBackpressureUseCase;

    @Mock private DeliverCallerTelemetryUseCase deliverCallerTelemetryUseCase;

    @Mock private ManageCallSessionUseCase manageCallSessionUseCase;

    @InjectMocks private CallControlSignalingConsumer consumer;

    @Test
    @DisplayName("onCallControlRecord delegates BargeInInterrupt to InterruptPlaybackUseCase")
    void delegatesBargeInInterrupt() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        BargeInInterrupt interrupt = new BargeInInterrupt(callId, 10L, Instant.now(), 50L);
        ConsumerRecord<String, CallControlEnvelope> record =
                new ConsumerRecord<>(TOPIC, 0, 100L, callId.toString(), interrupt);

        consumer.onCallControlRecord(record);

        verify(interruptPlaybackUseCase).interruptPlayback(sessionId);
    }

    @Test
    @DisplayName("onCallControlRecord delegates BackpressureSignal to ApplyBackpressureUseCase")
    void delegatesBackpressureSignal() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        BackpressureSignal backpressure =
                new BackpressureSignal(callId, 5L, Instant.now(), true, 85);
        ConsumerRecord<String, CallControlEnvelope> record =
                new ConsumerRecord<>(TOPIC, 0, 101L, callId.toString(), backpressure);

        consumer.onCallControlRecord(record);

        verify(applyBackpressureUseCase).applyBackpressure(sessionId, true, 85);
        verify(interruptPlaybackUseCase, never()).interruptPlayback(any());
    }

    @Test
    @DisplayName(
            "onCallControlRecord delegates CallTelemetrySignal to DeliverCallerTelemetryUseCase")
    void delegatesCallTelemetrySignal() {
        CallId callId = CallId.generate();
        CallTelemetrySignal signal =
                CallTelemetrySignal.botTranscript(
                        callId, 7L, Instant.now(), "Please state your booking reference.");
        ConsumerRecord<String, CallControlEnvelope> record =
                new ConsumerRecord<>(TOPIC, 0, 104L, callId.toString(), signal);

        consumer.onCallControlRecord(record);

        verify(deliverCallerTelemetryUseCase).deliverTelemetry(signal);
        verify(interruptPlaybackUseCase, never()).interruptPlayback(any());
    }

    @Test
    @DisplayName("onCallControlRecord isolates DeliverCallerTelemetryUseCase exceptions safely")
    void isolatesTelemetryExceptions() {
        CallId callId = CallId.generate();
        CallTelemetrySignal signal =
                CallTelemetrySignal.callState(callId, 8L, Instant.now(), "GREETING");
        ConsumerRecord<String, CallControlEnvelope> record =
                new ConsumerRecord<>(TOPIC, 0, 105L, callId.toString(), signal);

        doThrow(new RuntimeException("Simulated telemetry failure"))
                .when(deliverCallerTelemetryUseCase)
                .deliverTelemetry(signal);

        assertThatCode(() -> consumer.onCallControlRecord(record)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("onCallControlRecord handles null record or null value safely")
    void handlesNullRecordSafely() {
        assertThatCode(() -> consumer.onCallControlRecord(null)).doesNotThrowAnyException();

        ConsumerRecord<String, CallControlEnvelope> nullValueRecord =
                new ConsumerRecord<>(TOPIC, 0, 102L, "key", null);
        assertThatCode(() -> consumer.onCallControlRecord(nullValueRecord))
                .doesNotThrowAnyException();

        verify(interruptPlaybackUseCase, never()).interruptPlayback(any());
    }

    @Test
    @DisplayName(
            "onCallControlRecord catches and logs exceptions from use case without propagating")
    void handlesUseCaseExceptionGracefully() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        BargeInInterrupt interrupt = new BargeInInterrupt(callId, 1L, Instant.now());
        ConsumerRecord<String, CallControlEnvelope> record =
                new ConsumerRecord<>(TOPIC, 0, 103L, callId.toString(), interrupt);

        doThrow(new RuntimeException("Simulated use case failure"))
                .when(interruptPlaybackUseCase)
                .interruptPlayback(sessionId);

        assertThatCode(() -> consumer.onCallControlRecord(record)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "onCallControlRecord delivers HANDOFF_COMPLETED and terminates session with"
                    + " OPERATOR_COMPLETED")
    void deliversHandoffCompletedAndTerminatesSession() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        CallTelemetrySignal signal =
                CallTelemetrySignal.handoffCompleted(
                        callId, 12L, Instant.now(), "op-alex-1", "Rebooked SW-210");
        ConsumerRecord<String, CallControlEnvelope> record =
                new ConsumerRecord<>(TOPIC, 0, 106L, callId.toString(), signal);

        consumer.onCallControlRecord(record);

        verify(deliverCallerTelemetryUseCase).deliverTelemetry(signal);
        verify(manageCallSessionUseCase)
                .terminateSession(sessionId, DisconnectReason.OPERATOR_COMPLETED);
    }

    @Test
    @DisplayName(
            "onCallControlRecord handles CallSessionNotFoundException gracefully on"
                    + " HANDOFF_COMPLETED")
    void handlesMissingSessionGracefullyOnHandoffCompleted() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        CallTelemetrySignal signal =
                CallTelemetrySignal.handoffCompleted(
                        callId, 13L, Instant.now(), "op-alex-1", "Rebooked SW-210");
        ConsumerRecord<String, CallControlEnvelope> record =
                new ConsumerRecord<>(TOPIC, 0, 107L, callId.toString(), signal);

        doThrow(new CallSessionNotFoundException(sessionId))
                .when(manageCallSessionUseCase)
                .terminateSession(sessionId, DisconnectReason.OPERATOR_COMPLETED);

        assertThatCode(() -> consumer.onCallControlRecord(record)).doesNotThrowAnyException();
        verify(deliverCallerTelemetryUseCase).deliverTelemetry(signal);
    }

    @Test
    @DisplayName(
            "onCallControlRecord marks session HANDOFF_READY on CALL_STATE: HANDOFF_READY and"
                    + " isolates CallSessionNotFoundException")
    void marksHandoffReadyAndIsolatesMissingSession() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        Instant ts = Instant.now();
        CallTelemetrySignal signal =
                CallTelemetrySignal.callState(callId, 14L, ts, "HANDOFF_READY");
        ConsumerRecord<String, CallControlEnvelope> record =
                new ConsumerRecord<>(TOPIC, 0, 108L, callId.toString(), signal);

        consumer.onCallControlRecord(record);

        verify(deliverCallerTelemetryUseCase).deliverTelemetry(signal);
        verify(bridgeOperatorAudioUseCase).markHandoffReady(sessionId, ts);

        doThrow(new CallSessionNotFoundException(sessionId))
                .when(bridgeOperatorAudioUseCase)
                .markHandoffReady(sessionId, ts);
        assertThatCode(() -> consumer.onCallControlRecord(record)).doesNotThrowAnyException();
    }
}
