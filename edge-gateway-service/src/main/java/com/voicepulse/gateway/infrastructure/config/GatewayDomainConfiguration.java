package com.voicepulse.gateway.infrastructure.config;

import com.voicepulse.gateway.domain.ports.outbound.AudioFramePublisherPort;
import com.voicepulse.gateway.domain.ports.outbound.AudioPlaybackControlPort;
import com.voicepulse.gateway.domain.ports.outbound.BotAudioDeliveryPort;
import com.voicepulse.gateway.domain.ports.outbound.CallControlPublisherPort;
import com.voicepulse.gateway.domain.ports.outbound.CallerTelemetryDeliveryPort;
import com.voicepulse.gateway.domain.ports.outbound.OperatorAudioBridgePort;
import com.voicepulse.gateway.domain.ports.outbound.SessionBackpressurePort;
import com.voicepulse.gateway.domain.ports.outbound.SessionRegistryPort;
import com.voicepulse.gateway.domain.service.BackpressureControlService;
import com.voicepulse.gateway.domain.service.BotAudioDeliveryService;
import com.voicepulse.gateway.domain.service.CallSessionService;
import com.voicepulse.gateway.domain.service.CallerTelemetryDeliveryService;
import com.voicepulse.gateway.domain.service.OperatorAudioBridgeService;
import com.voicepulse.gateway.infrastructure.echo.EchoLatencyTracker;
import com.voicepulse.gateway.infrastructure.echo.LoopbackAudioEchoAdapter;
import com.voicepulse.gateway.infrastructure.metrics.GatewayObservabilityProperties;
import com.voicepulse.gateway.infrastructure.metrics.MeteringAudioPlaybackControlDecorator;
import com.voicepulse.gateway.infrastructure.metrics.MeteringAudioPublisherDecorator;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.gateway.infrastructure.ws.WebSocketPlaybackControlAdapter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/** Spring configuration providing domain port and service beans with dependency inversion. */
@Configuration
@EnableConfigurationProperties({
    GatewayBridgeProperties.class,
    GatewayHandoffProperties.class,
    GatewayObservabilityProperties.class,
    GatewaySessionRegistryProperties.class
})
public class GatewayDomainConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public ConcurrentSessionRegistry concurrentSessionRegistry(
            GatewaySessionRegistryProperties sessionRegistryProperties) {
        return new ConcurrentSessionRegistry(sessionRegistryProperties);
    }

    @Bean
    @ConditionalOnMissingBean
    public SessionRegistryPort sessionRegistryPort(
            ConcurrentSessionRegistry concurrentSessionRegistry) {
        return concurrentSessionRegistry;
    }

    @Bean
    @ConditionalOnMissingBean
    public EchoLatencyTracker echoLatencyTracker() {
        return new EchoLatencyTracker();
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "voicepulse.gateway",
            name = "audio-publisher",
            havingValue = "loopback")
    @ConditionalOnMissingBean(AudioFramePublisherPort.class)
    public AudioFramePublisherPort loopbackAudioFramePublisherPort(
            ConcurrentSessionRegistry concurrentSessionRegistry,
            EchoLatencyTracker echoLatencyTracker) {
        return new LoopbackAudioEchoAdapter(concurrentSessionRegistry, echoLatencyTracker);
    }

    @Bean
    @ConditionalOnMissingBean(AudioPlaybackControlPort.class)
    public AudioPlaybackControlPort audioPlaybackControlPort(
            ConcurrentSessionRegistry concurrentSessionRegistry) {
        return new WebSocketPlaybackControlAdapter(concurrentSessionRegistry);
    }

    @Bean
    @Primary
    public AudioFramePublisherPort meteringAudioFramePublisherPort(
            AudioFramePublisherPort delegate, ObjectProvider<MeterRegistry> meterRegistryProvider) {
        MeterRegistry meterRegistry = meterRegistryProvider.getIfAvailable();
        if (meterRegistry == null) {
            return delegate;
        }
        return new MeteringAudioPublisherDecorator(delegate, meterRegistry);
    }

    @Bean
    @Primary
    public AudioPlaybackControlPort meteringAudioPlaybackControlPort(
            @Qualifier("webSocketPlaybackControlAdapter")
                    ObjectProvider<AudioPlaybackControlPort> webSocketAdapter,
            ObjectProvider<AudioPlaybackControlPort> allAdapters,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        AudioPlaybackControlPort delegate = webSocketAdapter.getIfAvailable();
        if (delegate == null) {
            delegate =
                    allAdapters
                            .orderedStream()
                            .filter(p -> !(p instanceof MeteringAudioPlaybackControlDecorator))
                            .findFirst()
                            .orElseThrow(
                                    () ->
                                            new IllegalStateException(
                                                    "No AudioPlaybackControlPort delegate found"));
        }
        MeterRegistry meterRegistry = meterRegistryProvider.getIfAvailable();
        if (meterRegistry == null) {
            return delegate;
        }
        return new MeteringAudioPlaybackControlDecorator(delegate, meterRegistry);
    }

    @Bean
    @ConditionalOnMissingBean
    public CallSessionService callSessionService(
            SessionRegistryPort sessionRegistryPort,
            AudioFramePublisherPort audioFramePublisherPort,
            AudioPlaybackControlPort audioPlaybackControlPort,
            OperatorAudioBridgePort operatorAudioBridgePort,
            CallControlPublisherPort callControlPublisherPort) {
        return new CallSessionService(
                sessionRegistryPort,
                audioFramePublisherPort,
                audioPlaybackControlPort,
                operatorAudioBridgePort,
                callControlPublisherPort);
    }

    @Bean
    @ConditionalOnMissingBean
    public OperatorAudioBridgeService operatorAudioBridgeService(
            SessionRegistryPort sessionRegistryPort,
            AudioPlaybackControlPort audioPlaybackControlPort,
            OperatorAudioBridgePort operatorAudioBridgePort) {
        return new OperatorAudioBridgeService(
                sessionRegistryPort, audioPlaybackControlPort, operatorAudioBridgePort);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(SessionBackpressurePort.class)
    public BackpressureControlService backpressureControlService(
            SessionRegistryPort sessionRegistryPort,
            SessionBackpressurePort sessionBackpressurePort) {
        return new BackpressureControlService(sessionRegistryPort, sessionBackpressurePort);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(BotAudioDeliveryPort.class)
    public BotAudioDeliveryService botAudioDeliveryService(
            SessionRegistryPort sessionRegistryPort, BotAudioDeliveryPort botAudioDeliveryPort) {
        return new BotAudioDeliveryService(sessionRegistryPort, botAudioDeliveryPort);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(CallerTelemetryDeliveryPort.class)
    public CallerTelemetryDeliveryService callerTelemetryDeliveryService(
            SessionRegistryPort sessionRegistryPort,
            CallerTelemetryDeliveryPort callerTelemetryDeliveryPort) {
        return new CallerTelemetryDeliveryService(sessionRegistryPort, callerTelemetryDeliveryPort);
    }
}
