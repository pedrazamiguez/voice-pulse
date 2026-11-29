package com.voicepulse.routing.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureObservability
@ActiveProfiles("test")
@DisplayName("Routing Handoff Actuator & Prometheus Integration Tests")
class RoutingHandoffActuatorIntegrationTest {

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
    @DisplayName("/actuator/prometheus exposes operator presence, queue depth, and Netty meters")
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
                .contains("voicepulse_active_operators")
                .contains("voicepulse_routing_queue_depth")
                .contains("jvm_buffer_total_capacity_bytes{id=\"direct\"}");
    }
}
