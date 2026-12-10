package com.voicepulse.gateway.infrastructure.ws;

import com.voicepulse.gateway.domain.model.DisconnectReason;
import com.voicepulse.gateway.domain.ports.inbound.ManageCallSessionUseCase;
import com.voicepulse.gateway.infrastructure.config.GatewayHandoffProperties;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Duration;
import java.util.Objects;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Delays caller WebSocket teardown after {@code HANDOFF_COMPLETED} so the Softphone can play its
 * completion chime, then terminates the session and completes the outbound sink, releasing every
 * queued Netty buffer via {@link ConcurrentSessionRegistry#completeGracefully}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HandoffCompletionDrainer {

    private final @NonNull GatewayHandoffProperties properties;
    private final @NonNull ConcurrentSessionRegistry sessionRegistry;
    private final @NonNull ManageCallSessionUseCase manageCallSessionUseCase;

    /** Schedules delayed termination and WebSocket completion for the given session. */
    public void scheduleClose(CallSessionId sessionId) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        Mono.delay(Duration.ofMillis(properties.completionDrainMs()))
                .subscribe(ignored -> closeNow(sessionId));
    }

    void closeNow(CallSessionId sessionId) {
        try {
            manageCallSessionUseCase.terminateSession(
                    sessionId, DisconnectReason.OPERATOR_COMPLETED);
        } catch (Exception ex) {
            log.debug(
                    "Session termination after handoff drain skipped: callId={}, error={}",
                    sessionId,
                    ex.getMessage());
        } finally {
            sessionRegistry.completeGracefully(sessionId);
        }
    }
}
