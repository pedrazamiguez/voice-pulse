package com.voicepulse.gateway.infrastructure.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voicepulse.gateway.domain.model.BotAudioDeliveryOutcome;
import com.voicepulse.gateway.domain.ports.inbound.DeliverBotAudioUseCase;
import com.voicepulse.shared.event.OutboundAudioChunkEnvelope;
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
@DisplayName("KafkaOutboundAudioConsumer Unit Tests")
class KafkaOutboundAudioConsumerTest {

    private static final String TOPIC = "telephony.calls.outbound";

    @Mock private DeliverBotAudioUseCase deliverBotAudioUseCase;

    @InjectMocks private KafkaOutboundAudioConsumer consumer;

    @Test
    @DisplayName("onOutboundAudioRecord delegates OutboundAudioChunkEnvelope to use case")
    void delegatesOutboundAudioEnvelope() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        OutboundAudioChunkEnvelope envelope =
                new OutboundAudioChunkEnvelope(callId, 1L, 0L, Instant.now(), new byte[640], false);
        ConsumerRecord<String, OutboundAudioChunkEnvelope> record =
                new ConsumerRecord<>(TOPIC, 0, 42L, callId.toString(), envelope);

        when(deliverBotAudioUseCase.deliverBotAudio(envelope))
                .thenReturn(new BotAudioDeliveryOutcome.Delivered(sessionId, 1L, 0L, 640));

        consumer.onOutboundAudioRecord(record);

        verify(deliverBotAudioUseCase).deliverBotAudio(envelope);
    }

    @Test
    @DisplayName("onOutboundAudioRecord handles all delivery outcomes cleanly")
    void handlesAllOutcomesWithoutException() {
        CallId callId = CallId.generate();
        CallSessionId sessionId = CallSessionId.fromCallId(callId);
        OutboundAudioChunkEnvelope envelope =
                new OutboundAudioChunkEnvelope(callId, 2L, 1L, Instant.now(), new byte[320], true);
        ConsumerRecord<String, OutboundAudioChunkEnvelope> record =
                new ConsumerRecord<>(TOPIC, 0, 43L, callId.toString(), envelope);

        when(deliverBotAudioUseCase.deliverBotAudio(envelope))
                .thenReturn(new BotAudioDeliveryOutcome.PreemptedByBridge(sessionId, "op-1"))
                .thenReturn(new BotAudioDeliveryOutcome.SessionTerminated(sessionId))
                .thenReturn(new BotAudioDeliveryOutcome.SessionNotFound(sessionId))
                .thenReturn(new BotAudioDeliveryOutcome.EmptySentinelIgnored(sessionId, 2L, 1L))
                .thenReturn(new BotAudioDeliveryOutcome.TransportUnavailable(sessionId));

        for (int i = 0; i < 5; i++) {
            assertThatCode(() -> consumer.onOutboundAudioRecord(record)).doesNotThrowAnyException();
        }
    }

    @Test
    @DisplayName("onOutboundAudioRecord ignores null record or null value safely")
    void handlesNullRecordSafely() {
        assertThatCode(() -> consumer.onOutboundAudioRecord(null)).doesNotThrowAnyException();

        ConsumerRecord<String, OutboundAudioChunkEnvelope> nullValue =
                new ConsumerRecord<>(TOPIC, 0, 44L, "key", null);
        assertThatCode(() -> consumer.onOutboundAudioRecord(nullValue)).doesNotThrowAnyException();

        verify(deliverBotAudioUseCase, never()).deliverBotAudio(any());
    }

    @Test
    @DisplayName("onOutboundAudioRecord catches use case exceptions without propagating")
    void catchesUseCaseException() {
        CallId callId = CallId.generate();
        OutboundAudioChunkEnvelope envelope =
                new OutboundAudioChunkEnvelope(callId, 1L, 0L, Instant.now(), new byte[640], false);
        ConsumerRecord<String, OutboundAudioChunkEnvelope> record =
                new ConsumerRecord<>(TOPIC, 0, 45L, callId.toString(), envelope);

        doThrow(new RuntimeException("Simulated delivery failure"))
                .when(deliverBotAudioUseCase)
                .deliverBotAudio(envelope);

        assertThatCode(() -> consumer.onOutboundAudioRecord(record)).doesNotThrowAnyException();
    }
}
