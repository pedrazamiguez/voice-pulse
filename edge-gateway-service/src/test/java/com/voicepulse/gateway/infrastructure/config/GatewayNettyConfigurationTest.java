package com.voicepulse.gateway.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.netty.buffer.PooledByteBufAllocator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

@DisplayName("GatewayNettyConfiguration & GatewayNettyProperties Tests")
class GatewayNettyConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withConfiguration(
                            AutoConfigurations.of(GatewayNettyServerConfiguration.class));

    @Test
    @DisplayName("Loads Netty properties and PooledByteBufAllocator bean from application.yml")
    void loadsNettyBeansFromApplicationYml() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasSingleBean(GatewayNettyProperties.class);
                    assertThat(context).hasSingleBean(PooledByteBufAllocator.class);
                    assertThat(context).hasBean("gatewayNettyServerCustomizer");

                    GatewayNettyProperties props = context.getBean(GatewayNettyProperties.class);
                    assertThat(props.workerThreads()).isEqualTo(8);
                    assertThat(props.directArenas()).isEqualTo(8);
                    assertThat(props.pageSize()).isEqualTo(8192);
                    assertThat(props.maxOrder()).isEqualTo(9);
                    assertThat(props.soBacklog()).isEqualTo(4096);
                });
    }

    @Test
    @DisplayName("Rejects invalid Netty property values fail-fast")
    void rejectsInvalidNettyProperties() {
        assertThatThrownBy(
                        () ->
                                new GatewayNettyProperties(
                                        0, 8, 2, 8192, 9, 256, 64, 4096, 32768, 65536))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                new GatewayNettyProperties(
                                        8, 8, 2, 3000, 9, 256, 64, 4096, 32768, 65536))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                new GatewayNettyProperties(
                                        8, 8, 2, 8192, 9, 256, 64, 4096, 65536, 32768))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
