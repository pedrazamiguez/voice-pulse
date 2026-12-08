package com.voicepulse.conversation.domain.vad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.instancio.Instancio;
import org.instancio.Select;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("BargeInGateConfig Domain Contract Tests")
class BargeInGateConfigTest {

    @Nested
    @DisplayName("Default Configuration Invariants")
    class DefaultConfigTests {

        @Test
        @DisplayName("defaultConfig() initializes with live telephony stabilization bounds")
        void defaultConfigShouldMatchExpectedDefaults() {
            BargeInGateConfig config = BargeInGateConfig.defaultConfig();

            assertThat(config.greetingGracePeriodMs()).isEqualTo(2500L);
            assertThat(config.minConsecutiveSpeechFrames()).isEqualTo(5);
            assertThat(config.minEnergyThreshold()).isEqualTo(500.0);
        }
    }

    @Nested
    @DisplayName("Parameter Validation & Boundary Defense")
    class ParameterValidationTests {

        @Test
        @DisplayName("Valid custom values including zero grace period instantiate cleanly")
        void validCustomValuesShouldInstantiate() {
            BargeInGateConfig config = new BargeInGateConfig(0L, 1, 750.0);

            assertThat(config.greetingGracePeriodMs()).isZero();
            assertThat(config.minConsecutiveSpeechFrames()).isEqualTo(1);
            assertThat(config.minEnergyThreshold()).isEqualTo(750.0);
        }

        @Test
        @DisplayName("Rejects negative greetingGracePeriodMs")
        void rejectsNegativeGreetingGracePeriodMs() {
            assertThatThrownBy(() -> new BargeInGateConfig(-1L, 5, 500.0))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("greetingGracePeriodMs cannot be negative");
        }

        @Test
        @DisplayName("Rejects minConsecutiveSpeechFrames less than 1")
        void rejectsInvalidMinConsecutiveSpeechFrames() {
            assertThatThrownBy(() -> new BargeInGateConfig(2500L, 0, 500.0))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("minConsecutiveSpeechFrames must be >= 1");

            assertThatThrownBy(() -> new BargeInGateConfig(2500L, -3, 500.0))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("minConsecutiveSpeechFrames must be >= 1");
        }

        @Test
        @DisplayName("Rejects non-positive or non-finite minEnergyThreshold")
        void rejectsInvalidMinEnergyThreshold() {
            assertThatThrownBy(() -> new BargeInGateConfig(2500L, 5, 0.0))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("minEnergyThreshold must be finite and positive");

            assertThatThrownBy(() -> new BargeInGateConfig(2500L, 5, -10.0))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("minEnergyThreshold must be finite and positive");

            assertThatThrownBy(() -> new BargeInGateConfig(2500L, 5, Double.NaN))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("minEnergyThreshold must be finite and positive");

            assertThatThrownBy(() -> new BargeInGateConfig(2500L, 5, Double.POSITIVE_INFINITY))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("minEnergyThreshold must be finite and positive");
        }

        @Test
        @DisplayName("Instancio fixture generation with valid bounds")
        void instancioGenerationWithValidBounds() {
            BargeInGateConfig config =
                    Instancio.of(BargeInGateConfig.class)
                            .set(Select.field(BargeInGateConfig::greetingGracePeriodMs), 1800L)
                            .set(Select.field(BargeInGateConfig::minConsecutiveSpeechFrames), 4)
                            .set(Select.field(BargeInGateConfig::minEnergyThreshold), 650.0)
                            .create();

            assertThat(config).isNotNull();
            assertThat(config.greetingGracePeriodMs()).isEqualTo(1800L);
            assertThat(config.minConsecutiveSpeechFrames()).isEqualTo(4);
            assertThat(config.minEnergyThreshold()).isEqualTo(650.0);
        }
    }
}
