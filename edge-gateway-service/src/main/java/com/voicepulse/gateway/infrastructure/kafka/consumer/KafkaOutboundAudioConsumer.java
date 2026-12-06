package com.voicepulse.gateway.infrastructure.kafka.consumer;

import com.voicepulse.gateway.domain.model.BotAudioDeliveryOutcome;
import com.voicepulse.gateway.domain.ports.inbound.DeliverBotAudioUseCase;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Primary inbound Kafka adapter listening on {@code telephony.calls.outbound} to deliver
 * synthesized bot TTS audio frames to active caller WebSocket sessions.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaOutboundAudioConsumer {

    private final @NonNull DeliverBotAudioUseCase deliverBotAudioUseCase;

    @KafkaListener(
            topics = "${voicepulse.gateway.kafka.outbound-topic:telephony.calls.outbound}",
            groupId =
                    "${voicepulse.gateway.kafka.outbound-consumer.consumer-group:edge-gateway-outbound-workers}",
            containerFactory = "outboundAudioKafkaListenerContainerFactory")
    public void onOutboundAudioRecord(ConsumerRecord<String, OutboundAudioChunkEnvelope> record) {
        if (record == null || record.value() == null) {
            return;
        }

        OutboundAudioChunkEnvelope envelope = record.value();
        try {
            BotAudioDeliveryOutcome outcome = deliverBotAudioUseCase.deliverBotAudio(envelope);
            logOutcome(outcome, record.partition());
        } catch (Exception ex) {
            log.error(
                    "Failed to process outbound bot audio frame: callId={}, turnId={}, seq={},"
                            + " error={}",
                    envelope.callId(),
                    envelope.turnId(),
                    envelope.sequenceNumber(),
                    ex.getMessage(),
                    ex);
        }
    }

    private void logOutcome(BotAudioDeliveryOutcome outcome, int partition) {
        switch (outcome) {
            case BotAudioDeliveryOutcome.Delivered delivered ->
                    log.debug(
                            "Delivered outbound bot audio frame: callId={}, turnId={}, seq={},"
                                    + " bytes={}, partition={}",
                            delivered.sessionId(),
                            delivered.turnId(),
                            delivered.sequenceNumber(),
                            delivered.byteCount(),
                            partition);
            case BotAudioDeliveryOutcome.PreemptedByBridge preempted ->
                    log.debug(
                            "Preempted outbound bot audio frame due to operator bridge: callId={},"
                                    + " operatorId={}, partition={}",
                            preempted.sessionId(),
                            preempted.operatorId(),
                            partition);
            case BotAudioDeliveryOutcome.SessionTerminated terminated ->
                    log.debug(
                            "Ignored outbound bot audio frame for terminated session: callId={},"
                                    + " partition={}",
                            terminated.sessionId(),
                            partition);
            case BotAudioDeliveryOutcome.SessionNotFound notFound ->
                    log.debug(
                            "Ignored outbound bot audio frame for unknown session: callId={},"
                                    + " partition={}",
                            notFound.sessionId(),
                            partition);
            case BotAudioDeliveryOutcome.EmptySentinelIgnored ignored ->
                    log.debug(
                            "Ignored empty end-of-turn outbound sentinel: callId={}, turnId={},"
                                    + " seq={}, partition={}",
                            ignored.sessionId(),
                            ignored.turnId(),
                            ignored.sequenceNumber(),
                            partition);
            case BotAudioDeliveryOutcome.TransportUnavailable unavailable ->
                    log.warn(
                            "Caller WebSocket transport unavailable for outbound bot audio frame:"
                                    + " callId={}, partition={}",
                            unavailable.sessionId(),
                            partition);
        }
    }
}
