package com.voicepulse.gateway.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("GatewayHandoffProperties Fail-Fast Validation Tests")
class GatewayHandoffPropertiesTest {

    @Test
    @DisplayName("accepts positive drain")
    void acceptsPositive() {
        assertThat(new GatewayHandoffProperties(1500).completionDrainMs()).isEqualTo(1500);
    }

    @Test
    @DisplayName("rejects non-positive drain")
    void rejectsNonPositive() {
        assertThatThrownBy(() -> new GatewayHandoffProperties(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GatewayHandoffProperties(-5))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
