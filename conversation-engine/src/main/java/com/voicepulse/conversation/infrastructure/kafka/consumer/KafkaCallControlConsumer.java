package com.voicepulse.conversation.infrastructure.kafka.consumer;

import com.voicepulse.conversation.domain.ports.inbound.ProgressConversationUseCase;
import com.voicepulse.conversation.infrastructure.kafka.sequence.MonotonicSequenceVerifier;
import com.voicepulse.conversation.infrastructure.kafka.worker.PinnedAudioWorkerPool;
import com.voicepulse.shared.event.BackpressureSignal;
import com.voicepulse.shared.event.BargeInInterrupt;
import com.voicepulse.shared.event.CallControlEnvelope;
import com.voicepulse.shared.event.CallStarted;
import com.voicepulse.shared.event.CallTelemetrySignal;
import com.voicepulse.shared.event.CallTerminated;
import com.voicepulse.shared.event.OperatorRerouteSignal;
import com.voicepulse.shared.model.CallId;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Primary inbound Kafka adapter consuming call lifecycle signaling from {@code
 * telephony.calls.control}.
 *
 * <p>Dispatches {@link CallStarted} and {@link CallTerminated} onto {@link PinnedAudioWorkerPool}
 * keyed by {@link CallId} so session greeting, audio turn processing, and teardown/eviction execute
 * strictly in sequence per call.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "voicepulse.conversation.kafka",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class KafkaCallControlConsumer {

    private final @NonNull PinnedAudioWorkerPool workerPool;
    private final @NonNull ProgressConversationUseCase progressConversationUseCase;
    private final @NonNull MonotonicSequenceVerifier sequenceVerifier;

    @KafkaListener(
            id = "callControlListener",
            topics = "${voicepulse.kafka.topics.control.name}",
            groupId = "${voicepulse.conversation.kafka.control-consumer.consumer-group}",
            containerFactory = "callControlKafkaListenerContainerFactory")
    public void onCallControlRecord(ConsumerRecord<String, CallControlEnvelope> record) {
        if (record == null || record.value() == null) {
            return;
        }

        CallControlEnvelope envelope = record.value();
        CallId callId = envelope.callId();

        switch (envelope) {
            case CallStarted started ->
                    workerPool.dispatch(
                            callId,
                            () -> {
                                log.info(
                                        "Starting conversation from CallStarted: callId={}, seq={}",
                                        callId,
                                        started.sequenceNumber());
                                progressConversationUseCase.startConversation(
                                        callId, started.timestamp());
                            });
            case CallTerminated terminated ->
                    workerPool.dispatch(
                            callId,
                            () -> {
                                log.info(
                                        "Terminating conversation from CallTerminated: callId={},"
                                                + " seq={}, reason={}",
                                        callId,
                                        terminated.sequenceNumber(),
                                        terminated.reason());
                                progressConversationUseCase.terminateConversation(
                                        callId, terminated.reason(), terminated.timestamp());
                                sequenceVerifier.evict(callId);
                            });
            case BargeInInterrupt ignored ->
                    log.debug(
                            "Ignoring BargeInInterrupt in conversation control consumer:"
                                    + " callId={}",
                            callId);
            case BackpressureSignal ignored ->
                    log.debug(
                            "Ignoring BackpressureSignal in conversation control consumer:"
                                    + " callId={}",
                            callId);
            case OperatorRerouteSignal reroute ->
                    workerPool.dispatch(
                            callId,
                            () -> {
                                log.info(
                                        "Transferring conversation from OperatorRerouteSignal:"
                                                + " callId={}, seq={}, operatorId={}",
                                        callId,
                                        reroute.sequenceNumber(),
                                        reroute.operatorId());
                                progressConversationUseCase.transferToOperator(
                                        callId, reroute.operatorId(), reroute.timestamp());
                            });
            case CallTelemetrySignal ignored ->
                    log.debug(
                            "Ignoring CallTelemetrySignal in conversation control consumer:"
                                    + " callId={}, type={}",
                            callId,
                            ignored.telemetryType());
        }
    }
}
