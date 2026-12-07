package com.voicepulse.gateway.infrastructure.ws;

/**
 * Inbound WebSocket JSON text control command sent by the caller Softphone to measure WebSocket
 * round-trip latency.
 *
 * @param type control command discriminator (expected {@code "PING"})
 * @param ts high-resolution client timestamp echoed verbatim in {@link CallerPongWsDto}
 */
public record CallerPingCommand(String type, Double ts) {}
