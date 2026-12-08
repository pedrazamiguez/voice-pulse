package com.voicepulse.conversation.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.conversation.domain.vad.BargeInGateConfig;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

@DisplayName("BargeInGateProperties & Spring Binding Tests")
class BargeInGatePropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withUserConfiguration(ConversationApplicationConfiguration.class);

    @Nested
    @DisplayName("Spring Context Binding")
    class ContextBindingTests {

        @Test
        @DisplayName("Binds voicepulse.conversation.barge-in defaults from application.yml")
        void shouldBindDefaultsFromApplicationYml() {
            contextRunner.run(
                    context -> {
                        assertThat(context).hasSingleBean(BargeInGateProperties.class);
                        assertThat(context).hasSingleBean(BargeInGateConfig.class);

                        BargeInGateProperties props = context.getBean(BargeInGateProperties.class);
                        assertThat(props.greetingGracePeriod()).isEqualTo(Duration.ofMillis(2500));
                        assertThat(props.minConsecutiveSpeechFrames()).isEqualTo(5);
                        assertThat(props.minEnergyThreshold()).isEqualTo(500.0);

                        BargeInGateConfig domainConfig = context.getBean(BargeInGateConfig.class);
                        assertThat(domainConfig.greetingGracePeriodMs()).isEqualTo(2500L);
                        assertThat(domainConfig.minConsecutiveSpeechFrames()).isEqualTo(5);
                        assertThat(domainConfig.minEnergyThreshold()).isEqualTo(500.0);
                    });
        }

        @Test
        @DisplayName("Binds custom barge-in property overrides into BargeInGateConfig")
        void shouldBindCustomOverrides() {
            contextRunner
                    .withPropertyValues(
                            "voicepulse.conversation.barge-in.greeting-grace-period=3s",
                            "voicepulse.conversation.barge-in.min-consecutive-speech-frames=7",
                            "voicepulse.conversation.barge-in.min-energy-threshold=750.0")
                    .run(
                            context -> {
                                BargeInGateConfig domainConfig =
                                        context.getBean(BargeInGateConfig.class);
                                assertThat(domainConfig.greetingGracePeriodMs()).isEqualTo(3000L);
                                assertThat(domainConfig.minConsecutiveSpeechFrames()).isEqualTo(7);
                                assertThat(domainConfig.minEnergyThreshold()).isEqualTo(750.0);
                            });
        }
    }

    @Nested
    @DisplayName("Fail-Fast Compact Constructor Validation")
    class ValidationTests {

        @Test
        @DisplayName("Rejects null or negative greetingGracePeriod")
        void shouldRejectInvalidGreetingGracePeriod() {
            assertThatThrownBy(() -> new BargeInGateProperties(null, 5, 500.0))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("greetingGracePeriod");

            Duration negativeGrace = Duration.ofMillis(-100);
            assertThatThrownBy(() -> new BargeInGateProperties(negativeGrace, 5, 500.0))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("greetingGracePeriod");
        }

        @Test
        @DisplayName("Rejects minConsecutiveSpeechFrames less than 1")
        void shouldRejectInvalidMinConsecutiveSpeechFrames() {
            Duration validGrace = Duration.ofMillis(2500);
            assertThatThrownBy(() -> new BargeInGateProperties(validGrace, 0, 500.0))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("minConsecutiveSpeechFrames");
        }

        @Test
        @DisplayName("Rejects non-positive or non-finite minEnergyThreshold")
        void shouldRejectInvalidMinEnergyThreshold() {
            Duration validGrace = Duration.ofMillis(2500);
            assertThatThrownBy(() -> new BargeInGateProperties(validGrace, 5, 0.0))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("minEnergyThreshold");

            assertThatThrownBy(() -> new BargeInGateProperties(validGrace, 5, Double.NaN))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("minEnergyThreshold");
        }

        @Test
        @DisplayName("Context startup fails fast when invalid property override is provided")
        void shouldFailContextStartupOnInvalidOverride() {
            contextRunner
                    .withPropertyValues(
                            "voicepulse.conversation.barge-in.min-consecutive-speech-frames=0")
                    .run(context -> assertThat(context).hasFailed());
        }
    }
}
