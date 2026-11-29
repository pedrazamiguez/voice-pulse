package com.voicepulse.conversation.infrastructure.metrics;

import com.voicepulse.conversation.domain.ports.outbound.CallControlDispatcherPort;
import com.voicepulse.conversation.domain.ports.outbound.ConversationDialogProcessorPort;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Fallback;
import org.springframework.context.annotation.Primary;

/**
 * Spring configuration wiring primary Micrometer metering decorators around {@link
 * ConversationDialogProcessorPort} and {@link CallControlDispatcherPort} when a {@link
 * MeterRegistry} is present.
 */
@Configuration
public class ConversationMetricsConfiguration {

    @Bean
    @Primary
    public ConversationDialogProcessorPort meteringConversationDialogProcessor(
            List<ConversationDialogProcessorPort> delegates,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        ConversationDialogProcessorPort delegate =
                selectPrimaryDelegate(
                        delegates,
                        MeteringConversationDialogDecorator.class,
                        "ConversationDialogProcessorPort");
        MeterRegistry meterRegistry = meterRegistryProvider.getIfAvailable();
        if (meterRegistry == null) {
            return delegate;
        }
        return new MeteringConversationDialogDecorator(delegate, meterRegistry);
    }

    @Bean
    @Primary
    public CallControlDispatcherPort meteringCallControlDispatcher(
            List<CallControlDispatcherPort> delegates,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        CallControlDispatcherPort delegate =
                selectPrimaryDelegate(
                        delegates,
                        MeteringCallControlDispatcherDecorator.class,
                        "CallControlDispatcherPort");
        MeterRegistry meterRegistry = meterRegistryProvider.getIfAvailable();
        if (meterRegistry == null) {
            return delegate;
        }
        return new MeteringCallControlDispatcherDecorator(delegate, meterRegistry);
    }

    private <T> T selectPrimaryDelegate(
            List<T> delegates, Class<?> decoratorClass, String portName) {
        List<T> candidates =
                delegates.stream().filter(bean -> !decoratorClass.isInstance(bean)).toList();
        return candidates.stream()
                .filter(bean -> !bean.getClass().isAnnotationPresent(Fallback.class))
                .findFirst()
                .or(() -> candidates.stream().findFirst())
                .orElseThrow(() -> new IllegalStateException("No " + portName + " delegate found"));
    }
}
