package com.voicepulse.routing.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("RoutingObservabilityProperties Unit Tests")
class RoutingObservabilityPropertiesTest {

    @Test
    @DisplayName("Accepts strictly positive metricsRefreshInterval")
    void acceptsValidInterval() {
        RoutingObservabilityProperties properties =
                new RoutingObservabilityProperties(Duration.ofSeconds(5));
        assertThat(properties.metricsRefreshInterval()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    @DisplayName("Fails fast when metricsRefreshInterval is null, zero, or negative")
    void failsFastWhenIntervalInvalid() {
        assertThatThrownBy(() -> new RoutingObservabilityProperties(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metricsRefreshInterval");
        assertThatThrownBy(() -> new RoutingObservabilityProperties(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metricsRefreshInterval");
        assertThatThrownBy(() -> new RoutingObservabilityProperties(Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metricsRefreshInterval");
    }
}
