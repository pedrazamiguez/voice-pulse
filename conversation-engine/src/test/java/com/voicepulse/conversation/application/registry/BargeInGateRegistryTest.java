package com.voicepulse.conversation.application.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.conversation.domain.statemachine.CallSessionState;
import com.voicepulse.conversation.domain.vad.BargeInEvaluationResult;
import com.voicepulse.conversation.domain.vad.BargeInGateConfig;
import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("BargeInGateRegistry Unit Tests")
class BargeInGateRegistryTest {

    private static final Instant T0 = Instant.parse("2026-12-08T10:00:00Z");

    private BargeInGateRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new BargeInGateRegistry(BargeInGateConfig.defaultConfig());
    }

    @Test
    @DisplayName("Isolates consecutive speech frame tracking per CallId")
    void evaluate_isolatesStatePerCallId() {
        CallId call1 = CallId.generate();
        CallId call2 = CallId.generate();
        CallSessionState triage =
                new CallSessionState.DisruptionTriage("A8F9X2", "Andres", "SW-104", T0);
        BargeInEvaluationResult speech = BargeInEvaluationResult.triggered(1200.0, 0.9);

        for (int i = 0; i < 4; i++) {
            assertThat(registry.evaluate(call1, speech, triage, T0.plusMillis(i * 20L))).isFalse();
        }
        assertThat(registry.consecutiveSpeechFrames(call1)).isEqualTo(4);
        assertThat(registry.consecutiveSpeechFrames(call2)).isZero();
        assertThat(registry.activeGateCount()).isEqualTo(1);

        assertThat(registry.evaluate(call2, speech, triage, T0)).isFalse();
        assertThat(registry.consecutiveSpeechFrames(call2)).isEqualTo(1);
        assertThat(registry.activeGateCount()).isEqualTo(2);

        assertThat(registry.evaluate(call1, speech, triage, T0.plusMillis(80L))).isTrue();
        assertThat(registry.consecutiveSpeechFrames(call1)).isEqualTo(5);
        assertThat(registry.consecutiveSpeechFrames(call2)).isEqualTo(1);
    }

    @Test
    @DisplayName("isWithinGracePeriod checks greeting window without allocating map entry")
    void isWithinGracePeriod_checksWithoutAllocating() {
        CallId callId = CallId.generate();
        CallSessionState greeting = new CallSessionState.Greeting(T0);

        assertThat(registry.isWithinGracePeriod(callId, greeting, T0.plusMillis(1000L))).isTrue();
        assertThat(registry.isWithinGracePeriod(callId, greeting, T0.plusMillis(2500L))).isFalse();
        assertThat(registry.activeGateCount()).isZero();
    }

    @Test
    @DisplayName("reset clears consecutive speech frames without evicting gate")
    void reset_clearsCounterWithoutEviction() {
        CallId callId = CallId.generate();
        CallSessionState triage =
                new CallSessionState.DisruptionTriage("A8F9X2", "Andres", "SW-104", T0);
        BargeInEvaluationResult speech = BargeInEvaluationResult.triggered(1200.0, 0.9);

        registry.evaluate(callId, speech, triage, T0);
        registry.evaluate(callId, speech, triage, T0.plusMillis(20L));
        assertThat(registry.consecutiveSpeechFrames(callId)).isEqualTo(2);

        registry.reset(callId);

        assertThat(registry.activeGateCount()).isEqualTo(1);
        assertThat(registry.consecutiveSpeechFrames(callId)).isZero();
    }

    @Test
    @DisplayName("remove clears and evicts per-call gate cleanly")
    void remove_clearsAndEvictsGate() {
        CallId callId = CallId.generate();
        CallSessionState triage =
                new CallSessionState.DisruptionTriage("A8F9X2", "Andres", "SW-104", T0);
        BargeInEvaluationResult speech = BargeInEvaluationResult.triggered(1200.0, 0.9);

        registry.evaluate(callId, speech, triage, T0);
        assertThat(registry.activeGateCount()).isEqualTo(1);

        registry.remove(callId);

        assertThat(registry.activeGateCount()).isZero();
        assertThat(registry.consecutiveSpeechFrames(callId)).isZero();
    }

    @Test
    @DisplayName("Rejects null arguments fail-fast")
    void methods_rejectNullArguments() {
        CallId callId = CallId.generate();
        CallSessionState greeting = new CallSessionState.Greeting(T0);
        BargeInEvaluationResult eval = BargeInEvaluationResult.none(0.0, 0.0);

        assertThatThrownBy(() -> new BargeInGateRegistry(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.evaluate(null, eval, greeting, T0))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.evaluate(callId, null, greeting, T0))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.evaluate(callId, eval, null, T0))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.evaluate(callId, eval, greeting, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.isWithinGracePeriod(null, greeting, T0))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.isWithinGracePeriod(callId, null, T0))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.isWithinGracePeriod(callId, greeting, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.reset(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.remove(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.consecutiveSpeechFrames(null))
                .isInstanceOf(NullPointerException.class);
    }
}
