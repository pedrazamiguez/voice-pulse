package com.voicepulse.conversation.infrastructure.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class ConversationTracingPropertiesTest {

    @Test
    void shouldAcceptValidProperties() {
        ConversationTracingProperties props =
                new ConversationTracingProperties(true, 50, Duration.ofMillis(100));

        assertThat(props.enabled()).isTrue();
        assertThat(props.audioFrameSampleInterval()).isEqualTo(50);
        assertThat(props.slowSpanThreshold()).isEqualTo(Duration.ofMillis(100));
    }

    @Test
    void shouldRejectNonPositiveSampleInterval() {
        assertThatThrownBy(() -> new ConversationTracingProperties(true, 0, Duration.ofMillis(100)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectNullOrNonPositiveThreshold() {
        assertThatThrownBy(() -> new ConversationTracingProperties(true, 50, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ConversationTracingProperties(true, 50, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
