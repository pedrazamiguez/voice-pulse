package com.voicepulse.gateway.infrastructure.ws;

import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.voicepulse.gateway.domain.model.DisconnectReason;
import com.voicepulse.gateway.domain.ports.inbound.ManageCallSessionUseCase;
import com.voicepulse.gateway.infrastructure.config.GatewayHandoffProperties;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.shared.model.CallId;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("HandoffCompletionDrainer Tests")
class HandoffCompletionDrainerTest {

    @Mock private ConcurrentSessionRegistry sessionRegistry;
    @Mock private ManageCallSessionUseCase manageCallSessionUseCase;

    @Test
    @DisplayName("scheduleClose defers termination and WebSocket completion until drain elapses")
    void scheduleCloseDefersTeardown() {
        HandoffCompletionDrainer drainer =
                new HandoffCompletionDrainer(
                        new GatewayHandoffProperties(300),
                        sessionRegistry,
                        manageCallSessionUseCase);
        CallSessionId sessionId = CallSessionId.fromCallId(CallId.generate());

        drainer.scheduleClose(sessionId);

        verifyNoInteractions(sessionRegistry, manageCallSessionUseCase);
        InOrder order = inOrder(manageCallSessionUseCase, sessionRegistry);
        await().atMost(Duration.ofSeconds(3))
                .untilAsserted(() -> verify(sessionRegistry).completeGracefully(sessionId));
        order.verify(manageCallSessionUseCase)
                .terminateSession(sessionId, DisconnectReason.OPERATOR_COMPLETED);
        order.verify(sessionRegistry).completeGracefully(sessionId);
    }
}
