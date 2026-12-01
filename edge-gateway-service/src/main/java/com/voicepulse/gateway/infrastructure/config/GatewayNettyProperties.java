package com.voicepulse.gateway.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast configuration properties for Netty Reactor server event-loop, allocator arenas, and
 * socket watermarks mapped to {@code voicepulse.gateway.netty}.
 */
@ConfigurationProperties(prefix = "voicepulse.gateway.netty")
public record GatewayNettyProperties(
        int workerThreads,
        int directArenas,
        int heapArenas,
        int pageSize,
        int maxOrder,
        int smallCacheSize,
        int normalCacheSize,
        int soBacklog,
        int writeBufferLowWaterMark,
        int writeBufferHighWaterMark) {

    public GatewayNettyProperties {
        if (workerThreads <= 0) {
            throw new IllegalArgumentException(
                    "workerThreads must be positive, got: " + workerThreads);
        }
        if (directArenas < 0) {
            throw new IllegalArgumentException(
                    "directArenas must be non-negative, got: " + directArenas);
        }
        if (heapArenas < 0) {
            throw new IllegalArgumentException(
                    "heapArenas must be non-negative, got: " + heapArenas);
        }
        if (pageSize < 4096 || Integer.bitCount(pageSize) != 1) {
            throw new IllegalArgumentException(
                    "pageSize must be a power of 2 >= 4096, got: " + pageSize);
        }
        if (maxOrder < 0 || maxOrder > 14) {
            throw new IllegalArgumentException(
                    "maxOrder must be between 0 and 14, got: " + maxOrder);
        }
        if (smallCacheSize < 0) {
            throw new IllegalArgumentException(
                    "smallCacheSize must be non-negative, got: " + smallCacheSize);
        }
        if (normalCacheSize < 0) {
            throw new IllegalArgumentException(
                    "normalCacheSize must be non-negative, got: " + normalCacheSize);
        }
        if (soBacklog <= 0) {
            throw new IllegalArgumentException("soBacklog must be positive, got: " + soBacklog);
        }
        if (writeBufferLowWaterMark <= 0) {
            throw new IllegalArgumentException(
                    "writeBufferLowWaterMark must be positive, got: " + writeBufferLowWaterMark);
        }
        if (writeBufferHighWaterMark <= writeBufferLowWaterMark) {
            throw new IllegalArgumentException(
                    "writeBufferHighWaterMark ("
                            + writeBufferHighWaterMark
                            + ") must be greater than writeBufferLowWaterMark ("
                            + writeBufferLowWaterMark
                            + ")");
        }
    }
}
