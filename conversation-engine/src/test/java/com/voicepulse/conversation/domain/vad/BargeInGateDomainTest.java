package com.voicepulse.conversation.domain.vad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.conversation.domain.statemachine.CallSessionState;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("BargeInGate Pure Domain Tests")
class BargeInGateDomainTest {

    private static final Instant GREETED_AT = Instant.parse("2026-12-08T10:00:00Z");

    private BargeInGate gate;
    private CallSessionState greetingState;
    private CallSessionState triageState;

    @BeforeEach
    void setUp() {
        gate = new BargeInGate(BargeInGateConfig.defaultConfig());
        greetingState = new CallSessionState.Greeting(GREETED_AT);
        triageState =
                new CallSessionState.DisruptionTriage("A8F9X2", "Andres", "SW-104", GREETED_AT);
    }

    @Nested
    @DisplayName("Greeting Grace Period & Clock Skew")
    class GreetingGracePeriodTests {

        @Test
        @DisplayName("Suppresses barge-in during active 2500ms greeting grace period")
        void suppressesDuringGreetingGracePeriod() {
            BargeInEvaluationResult speech = BargeInEvaluationResult.triggered(750.0, 0.85);

            for (int i = 0; i < 10; i++) {
                Instant ts = GREETED_AT.plusMillis(700L + i * 20L);
                assertThat(gate.isWithinGracePeriod(greetingState, ts)).isTrue();
                assertThat(gate.evaluate(speech, greetingState, ts)).isFalse();
                assertThat(gate.consecutiveSpeechFrames()).isZero();
            }
        }

        @Test
        @DisplayName("Treats clock-skewed frames slightly before greetedAt as within grace period")
        void treatsClockSkewAsWithinGracePeriod() {
            Instant skewedTimestamp = GREETED_AT.minusMillis(250L);
            BargeInEvaluationResult speech = BargeInEvaluationResult.triggered(1200.0, 0.9);

            assertThat(gate.isWithinGracePeriod(greetingState, skewedTimestamp)).isTrue();
            assertThat(gate.evaluate(speech, greetingState, skewedTimestamp)).isFalse();
            assertThat(gate.consecutiveSpeechFrames()).isZero();
        }

        @Test
        @DisplayName("Allows sustained barge-in once exact grace boundary has elapsed")
        void allowsBargeInAtExactGraceBoundary() {
            BargeInEvaluationResult speech = BargeInEvaluationResult.triggered(1200.0, 0.9);
            Instant boundary = GREETED_AT.plusMillis(2500L);

            assertThat(gate.isWithinGracePeriod(greetingState, boundary)).isFalse();

            for (int i = 0; i < 4; i++) {
                assertThat(gate.evaluate(speech, greetingState, boundary.plusMillis(i * 20L)))
                        .isFalse();
            }
            assertThat(gate.evaluate(speech, greetingState, boundary.plusMillis(80L))).isTrue();
            assertThat(gate.consecutiveSpeechFrames()).isEqualTo(5);
        }

        @Test
        @DisplayName("Zero grace period disables greeting suppression even under clock skew")
        void zeroGracePeriodDisablesSuppression() {
            BargeInGate zeroGraceGate = new BargeInGate(new BargeInGateConfig(0L, 1, 500.0));
            Instant beforeGreeting = GREETED_AT.minusMillis(50L);
            BargeInEvaluationResult speech = BargeInEvaluationResult.triggered(900.0, 0.8);

            assertThat(zeroGraceGate.isWithinGracePeriod(greetingState, beforeGreeting)).isFalse();
            assertThat(zeroGraceGate.evaluate(speech, greetingState, beforeGreeting)).isTrue();
        }
    }

    @Nested
    @DisplayName("Sustained Speech Onset, Transient Rejection & Silence Reset")
    class SustainedOnsetTests {

        @Test
        @DisplayName("Rejects transient speech bursts shorter than minConsecutiveSpeechFrames")
        void rejectsTransientBurstOnNonGreetingTurn() {
            BargeInEvaluationResult speech = BargeInEvaluationResult.triggered(650.0, 0.75);
            BargeInEvaluationResult silence = BargeInEvaluationResult.none(10.0, 0.0);

            for (int i = 0; i < 4; i++) {
                assertThat(gate.evaluate(speech, triageState, GREETED_AT.plusMillis(i * 20L)))
                        .isFalse();
            }
            assertThat(gate.consecutiveSpeechFrames()).isEqualTo(4);

            // Single silence frame resets consecutive counter
            assertThat(gate.evaluate(silence, triageState, GREETED_AT.plusMillis(80L))).isFalse();
            assertThat(gate.consecutiveSpeechFrames()).isZero();
        }

        @Test
        @DisplayName("Rejects speech below configured minEnergyThreshold and resets counter")
        void rejectsSubThresholdEnergyAndResetsCounter() {
            BargeInGate strictGate = new BargeInGate(new BargeInGateConfig(2500L, 3, 800.0));
            BargeInEvaluationResult loud = BargeInEvaluationResult.triggered(950.0, 0.9);
            BargeInEvaluationResult quiet = BargeInEvaluationResult.triggered(600.0, 0.6);

            assertThat(strictGate.evaluate(loud, triageState, GREETED_AT)).isFalse();
            assertThat(strictGate.evaluate(loud, triageState, GREETED_AT.plusMillis(20L)))
                    .isFalse();
            assertThat(strictGate.consecutiveSpeechFrames()).isEqualTo(2);

            assertThat(strictGate.evaluate(quiet, triageState, GREETED_AT.plusMillis(40L)))
                    .isFalse();
            assertThat(strictGate.consecutiveSpeechFrames()).isZero();
        }

        @Test
        @DisplayName("Confirms barge-in on 5th consecutive speech frame during non-greeting turns")
        void confirmsSustainedBargeInDuringNonGreetingTurn() {
            BargeInEvaluationResult speech = BargeInEvaluationResult.triggered(1500.0, 0.95);

            assertThat(gate.isWithinGracePeriod(triageState, GREETED_AT)).isFalse();
            for (int i = 0; i < 4; i++) {
                assertThat(gate.evaluate(speech, triageState, GREETED_AT.plusMillis(i * 20L)))
                        .isFalse();
                assertThat(gate.consecutiveSpeechFrames()).isEqualTo(i + 1);
            }

            assertThat(gate.evaluate(speech, triageState, GREETED_AT.plusMillis(80L))).isTrue();
            assertThat(gate.consecutiveSpeechFrames()).isEqualTo(5);
        }

        @Test
        @DisplayName("reset() clears consecutive frame counter")
        void resetClearsConsecutiveSpeechFrames() {
            BargeInEvaluationResult speech = BargeInEvaluationResult.triggered(1500.0, 0.95);

            gate.evaluate(speech, triageState, GREETED_AT);
            gate.evaluate(speech, triageState, GREETED_AT.plusMillis(20L));
            assertThat(gate.consecutiveSpeechFrames()).isEqualTo(2);

            gate.reset();
            assertThat(gate.consecutiveSpeechFrames()).isZero();
            assertThat(gate.config()).isEqualTo(BargeInGateConfig.defaultConfig());
        }
    }

    @Nested
    @DisplayName("Fail-Fast Null Validation")
    class NullValidationTests {

        @Test
        @DisplayName("Rejects null constructor and method arguments")
        void rejectsNullArguments() {
            BargeInEvaluationResult eval = BargeInEvaluationResult.none(0.0, 0.0);

            assertThatThrownBy(() -> new BargeInGate(null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("config");
            assertThatThrownBy(() -> gate.isWithinGracePeriod(null, GREETED_AT))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("sessionState");
            assertThatThrownBy(() -> gate.isWithinGracePeriod(greetingState, null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("chunkTimestamp");
            assertThatThrownBy(() -> gate.evaluate(null, greetingState, GREETED_AT))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("evaluation");
            assertThatThrownBy(() -> gate.evaluate(eval, null, GREETED_AT))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("sessionState");
            assertThatThrownBy(() -> gate.evaluate(eval, greetingState, null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("chunkTimestamp");
        }
    }
}
