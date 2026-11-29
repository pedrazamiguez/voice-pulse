package com.voicepulse.routing.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("MeteringTicketIntentRecordInterceptor Unit Tests")
class MeteringTicketIntentRecordInterceptorTest {

    @Mock private Consumer<String, Object> consumer;

    @Test
    @DisplayName("Records voicepulse_handoff_dispatch_seconds across intercept and afterRecord")
    void interceptAndAfterRecord_recordsDispatchTimer() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        MeteringTicketIntentRecordInterceptor interceptor =
                new MeteringTicketIntentRecordInterceptor(meterRegistry);
        ConsumerRecord<String, Object> record =
                new ConsumerRecord<>("telephony.tickets.intent", 0, 1L, "call-1", "payload");

        ConsumerRecord<String, Object> returned = interceptor.intercept(record, consumer);
        interceptor.afterRecord(returned, consumer);

        assertThat(returned).isSameAs(record);
        Timer timer =
                meterRegistry
                        .find("voicepulse_handoff_dispatch_seconds")
                        .tag("stage", "kafka_consume")
                        .timer();
        assertThat(timer).isNotNull();
        assertThat(timer.count()).isEqualTo(1L);
    }
}
