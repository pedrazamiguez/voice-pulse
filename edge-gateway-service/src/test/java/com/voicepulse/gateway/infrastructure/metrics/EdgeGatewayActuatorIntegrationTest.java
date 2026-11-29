package com.voicepulse.gateway.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "voicepulse.gateway.audio-publisher=loopback",
            "voicepulse.gateway.observability.gateway-id=gw-it-01"
        })
@AutoConfigureObservability
@DisplayName("Edge Gateway Actuator & Prometheus Integration Tests")
class EdgeGatewayActuatorIntegrationTest {

    @Autowired private WebTestClient webTestClient;

    @Test
    @DisplayName("/actuator/health returns UP")
    void actuatorHealth_returnsUp() {
        webTestClient
                .get()
                .uri("/actuator/health")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.status")
                .isEqualTo("UP");
    }

    @Test
    @DisplayName("/actuator/prometheus exposes VoicePulse and Netty direct memory meters")
    void actuatorPrometheus_exposesExpectedMeters() {
        String body =
                webTestClient
                        .get()
                        .uri("/actuator/prometheus")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String.class)
                        .returnResult()
                        .getResponseBody();

        assertThat(body)
                .contains("voicepulse_active_calls")
                .contains("gateway_id=\"gw-it-01\"")
                .contains("voicepulse_audio_frames_ingested_total")
                .contains("voicepulse_echo_active_sessions")
                .contains("jvm_buffer_total_capacity_bytes{id=\"direct\"}");
    }
}
