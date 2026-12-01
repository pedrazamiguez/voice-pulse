package com.voicepulse.routing.infrastructure.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class RoutingTracingPropertiesTest {

    @Test
    void shouldAcceptValidProperties() {
        RoutingTracingProperties props = new RoutingTracingProperties(true, Duration.ofMillis(100));

        assertThat(props.enabled()).isTrue();
        assertThat(props.slowSpanThreshold()).isEqualTo(Duration.ofMillis(100));
    }

    @Test
    void shouldRejectNullOrNonPositiveThreshold() {
        assertThatThrownBy(() -> new RoutingTracingProperties(true, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RoutingTracingProperties(true, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RoutingTracingProperties(true, Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
