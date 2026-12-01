package com.voicepulse.gateway.infrastructure.config;

import io.netty.buffer.PooledByteBufAllocator;
import io.netty.channel.ChannelOption;
import io.netty.channel.WriteBufferWaterMark;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.embedded.netty.NettyReactiveWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.netty.resources.LoopResources;

/**
 * Configures the embedded Netty WebFlux server with explicit {@link PooledByteBufAllocator} arenas,
 * bounded event-loop threads, TCP_NODELAY, SO_BACKLOG, and write buffer watermarks for
 * high-concurrency audio streaming.
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(GatewayNettyProperties.class)
@RequiredArgsConstructor
public class GatewayNettyServerConfiguration {

    private final @NonNull GatewayNettyProperties nettyProperties;

    @Bean
    public PooledByteBufAllocator gatewayPooledByteBufAllocator() {
        return new PooledByteBufAllocator(
                true,
                nettyProperties.heapArenas(),
                nettyProperties.directArenas(),
                nettyProperties.pageSize(),
                nettyProperties.maxOrder(),
                nettyProperties.smallCacheSize(),
                nettyProperties.normalCacheSize(),
                true);
    }

    @Bean
    public WebServerFactoryCustomizer<NettyReactiveWebServerFactory> gatewayNettyServerCustomizer(
            PooledByteBufAllocator gatewayPooledByteBufAllocator) {
        return factory -> {
            LoopResources loopResources =
                    LoopResources.create("voicepulse-netty", nettyProperties.workerThreads(), true);
            factory.addServerCustomizers(
                    httpServer ->
                            httpServer
                                    .runOn(loopResources)
                                    .option(ChannelOption.SO_BACKLOG, nettyProperties.soBacklog())
                                    .childOption(ChannelOption.TCP_NODELAY, true)
                                    .childOption(
                                            ChannelOption.ALLOCATOR, gatewayPooledByteBufAllocator)
                                    .childOption(
                                            ChannelOption.WRITE_BUFFER_WATER_MARK,
                                            new WriteBufferWaterMark(
                                                    nettyProperties.writeBufferLowWaterMark(),
                                                    nettyProperties.writeBufferHighWaterMark())));
            log.info(
                    "Configured Netty WebFlux server: workerThreads={}, directArenas={},"
                            + " heapArenas={}, pageSize={}, maxOrder={}, soBacklog={},"
                            + " writeWaterMark=[{}, {}]",
                    nettyProperties.workerThreads(),
                    nettyProperties.directArenas(),
                    nettyProperties.heapArenas(),
                    nettyProperties.pageSize(),
                    nettyProperties.maxOrder(),
                    nettyProperties.soBacklog(),
                    nettyProperties.writeBufferLowWaterMark(),
                    nettyProperties.writeBufferHighWaterMark());
        };
    }
}
