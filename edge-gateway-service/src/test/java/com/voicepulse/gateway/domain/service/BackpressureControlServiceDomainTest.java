package com.voicepulse.gateway.domain.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.voicepulse.gateway.domain.exception.CallSessionNotFoundException;
import com.voicepulse.gateway.domain.model.CallSession;
import com.voicepulse.gateway.domain.ports.outbound.SessionBackpressurePort;
import com.voicepulse.gateway.domain.ports.outbound.SessionRegistryPort;
import com.voicepulse.shared.model.CallSessionId;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("BackpressureControlService Pure Domain Tests")
class BackpressureControlServiceDomainTest {

    @Mock private SessionRegistryPort sessionRegistry;
    @Mock private SessionBackpressurePort sessionBackpressurePort;

    @InjectMocks private BackpressureControlService service;

    @Test
    @DisplayName("Delegates backpressure pause and resume when session exists and ratio is valid")
    void delegatesBackpressureWhenSessionExists() {
        CallSessionId sessionId = CallSessionId.generate();
        CallSession session = CallSession.start(sessionId, Instant.now());
        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.of(session));

        service.applyBackpressure(sessionId, true, 85);
        service.applyBackpressure(sessionId, false, 35);

        verify(sessionBackpressurePort).updateBackpressure(sessionId, true, 85);
        verify(sessionBackpressurePort).updateBackpressure(sessionId, false, 35);
    }

    @Test
    @DisplayName("Throws CallSessionNotFoundException when session does not exist")
    void throwsWhenSessionNotFound() {
        CallSessionId sessionId = CallSessionId.generate();
        when(sessionRegistry.findById(sessionId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.applyBackpressure(sessionId, true, 90))
                .isInstanceOf(CallSessionNotFoundException.class);
        verifyNoInteractions(sessionBackpressurePort);
    }

    @Test
    @DisplayName("Rejects out-of-range buffer fill ratio percentages")
    void rejectsInvalidFillRatio() {
        CallSessionId sessionId = CallSessionId.generate();

        assertThatThrownBy(() -> service.applyBackpressure(sessionId, true, -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.applyBackpressure(sessionId, true, 101))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(sessionRegistry, sessionBackpressurePort);
    }

    @Test
    @DisplayName("Rejects null sessionId")
    void rejectsNullSessionId() {
        assertThatThrownBy(() -> service.applyBackpressure(null, true, 50))
                .isInstanceOf(NullPointerException.class);
        verifyNoInteractions(sessionRegistry, sessionBackpressurePort);
    }
}
