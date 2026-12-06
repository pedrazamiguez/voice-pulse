package com.voicepulse.loadgen.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("PropertiesLoadConfigAdapter Tests")
class PropertiesLoadConfigAdapterTest {

    @Test
    @DisplayName("Loads default classpath load-profiles.properties values")
    void loadsClasspathDefaults() {
        PropertiesLoadConfigAdapter adapter =
                new PropertiesLoadConfigAdapter("load-profiles.properties", k -> null, k -> null);

        assertThat(adapter.requireRawValue("voicepulse.load.profile")).isEqualTo("smoke");
        assertThat(adapter.requireRawValue("voicepulse.load.gateway.host")).isEqualTo("localhost");
        assertThat(
                        adapter.requireRawValue(
                                "voicepulse.load.profile.storm_surge.concurrent-callers"))
                .isEqualTo("10000");
        assertThat(adapter.requireRawValue("voicepulse.load.profile.soak.concurrent-callers"))
                .isEqualTo("100");
        assertThat(adapter.requireRawValue("voicepulse.load.profile.soak.ramp-seconds"))
                .isEqualTo("30");
        assertThat(adapter.requireRawValue("voicepulse.load.profile.soak.call-duration-seconds"))
                .isEqualTo("600");
    }

    @Test
    @DisplayName("Applies system property > environment variable > classpath precedence")
    void appliesOverridePrecedence() {
        Map<String, String> sysProps = Map.of("voicepulse.load.gateway.host", "sys.voicepulse");
        Map<String, String> envVars =
                Map.of(
                        "VOICEPULSE_LOAD_GATEWAY_HOST", "env.voicepulse",
                        "VOICEPULSE_LOAD_GATEWAY_PORT", "9090");

        PropertiesLoadConfigAdapter adapter =
                new PropertiesLoadConfigAdapter(
                        "load-profiles.properties", sysProps::get, envVars::get);

        assertThat(adapter.requireRawValue("voicepulse.load.gateway.host"))
                .isEqualTo("sys.voicepulse");
        assertThat(adapter.requireRawValue("voicepulse.load.gateway.port")).isEqualTo("9090");
        assertThat(adapter.requireRawValue("voicepulse.load.gateway.tls")).isEqualTo("false");
    }

    @Test
    @DisplayName("Fails fast on missing required keys or missing classpath resource")
    void failsFastOnMissingKeysOrResource() {
        PropertiesLoadConfigAdapter adapter = new PropertiesLoadConfigAdapter();

        assertThat(adapter.findRawValue("voicepulse.load.nonexistent")).isEmpty();
        assertThatThrownBy(() -> adapter.requireRawValue("voicepulse.load.nonexistent"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("voicepulse.load.nonexistent");

        assertThatThrownBy(() -> adapter.findRawValue(" "))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(
                        () ->
                                new PropertiesLoadConfigAdapter(
                                        "missing-file.properties", k -> null, k -> null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("missing-file.properties");
    }
}
