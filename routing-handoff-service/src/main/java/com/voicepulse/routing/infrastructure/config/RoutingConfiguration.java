package com.voicepulse.routing.infrastructure.config;

import com.voicepulse.routing.infrastructure.metrics.RoutingObservabilityProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers {@link RoutingProperties} and {@link RoutingObservabilityProperties} at startup. */
@Configuration
@EnableConfigurationProperties({RoutingProperties.class, RoutingObservabilityProperties.class})
public class RoutingConfiguration {}
