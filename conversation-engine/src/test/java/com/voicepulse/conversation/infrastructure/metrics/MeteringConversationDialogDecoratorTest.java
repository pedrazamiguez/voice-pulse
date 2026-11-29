package com.voicepulse.conversation.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voicepulse.conversation.domain.model.DialogTurnResult;
import com.voicepulse.conversation.domain.ports.outbound.ConversationDialogProcessorPort;
import com.voicepulse.conversation.domain.statemachine.ConversationSession;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import org.instancio.Instancio;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("MeteringConversationDialogDecorator Unit Tests")
class MeteringConversationDialogDecoratorTest {

    @Mock private ConversationDialogProcessorPort delegate;

    private SimpleMeterRegistry meterRegistry;
    private MeteringConversationDialogDecorator decorator;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        decorator = new MeteringConversationDialogDecorator(delegate, meterRegistry);
    }

    @Test
    @DisplayName("processTurn delegates and records LLM inference and TTFA timers")
    void processTurn_delegatesAndRecordsTimers() {
        ConversationSession session = Instancio.create(ConversationSession.class);
        DialogTurnResult expected = Instancio.create(DialogTurnResult.class);
        Instant now = Instant.now();
        when(delegate.processTurn(session, "Flight SW-104 delayed", now)).thenReturn(expected);

        DialogTurnResult actual = decorator.processTurn(session, "Flight SW-104 delayed", now);

        assertThat(actual).isEqualTo(expected);
        verify(delegate).processTurn(session, "Flight SW-104 delayed", now);

        Timer llmTimer = meterRegistry.find("voicepulse_llm_inference_seconds").timer();
        assertThat(llmTimer).isNotNull();
        assertThat(llmTimer.count()).isEqualTo(1L);

        Timer ttfaTimer = meterRegistry.find("voicepulse_ttfa_seconds").timer();
        assertThat(ttfaTimer).isNotNull();
        assertThat(ttfaTimer.count()).isEqualTo(1L);
    }
}
