package com.voicepulse.gateway.infrastructure.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class GatewayTracingPropertiesTest {

    @Test
    void shouldAcceptValidProperties() {
        GatewayTracingProperties props =
                new GatewayTracingProperties(true, 50, Duration.ofMillis(100));

        assertThat(props.enabled()).isTrue();
        assertThat(props.audioFrameSampleInterval()).isEqualTo(50);
        assertThat(props.slowSpanThreshold()).isEqualTo(Duration.ofMillis(100));
    }

    @Test
    void shouldRejectNonPositiveSampleInterval() {
        assertThatThrownBy(() -> new GatewayTracingProperties(true, 0, Duration.ofMillis(100)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GatewayTracingProperties(true, -5, Duration.ofMillis(100)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectNullOrNonPositiveSlowSpanThreshold() {
        assertThatThrownBy(() -> new GatewayTracingProperties(true, 50, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GatewayTracingProperties(true, 50, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GatewayTracingProperties(true, 50, Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
