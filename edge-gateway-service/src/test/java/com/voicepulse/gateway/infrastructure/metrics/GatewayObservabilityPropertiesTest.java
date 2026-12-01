package com.voicepulse.gateway.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("GatewayObservabilityProperties Unit Tests")
class GatewayObservabilityPropertiesTest {

    @Test
    @DisplayName("Accepts valid gatewayId")
    void acceptsValidGatewayId() {
        GatewayObservabilityProperties properties = new GatewayObservabilityProperties("gw-01");
        assertThat(properties.gatewayId()).isEqualTo("gw-01");
    }

    @Test
    @DisplayName("Fails fast when gatewayId is null or blank")
    void failsFastWhenGatewayIdInvalid() {
        assertThatThrownBy(() -> new GatewayObservabilityProperties(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("gatewayId");
        assertThatThrownBy(() -> new GatewayObservabilityProperties("   "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("gatewayId");
    }
}
