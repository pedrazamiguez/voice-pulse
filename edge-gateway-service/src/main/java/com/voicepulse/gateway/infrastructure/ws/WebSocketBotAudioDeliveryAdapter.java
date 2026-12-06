package com.voicepulse.gateway.infrastructure.ws;

import com.voicepulse.gateway.domain.ports.outbound.BotAudioDeliveryPort;
import com.voicepulse.gateway.infrastructure.registry.ConcurrentSessionRegistry;
import com.voicepulse.shared.model.CallSessionId;
import java.util.Objects;
import java.util.Optional;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;

/**
 * Secondary WebSocket adapter implementing {@link BotAudioDeliveryPort} by encoding synthesized 16
 * kHz Linear PCM frames into pooled Netty binary {@link WebSocketMessage} instances and emitting
 * them to {@link ConcurrentSessionRegistry}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebSocketBotAudioDeliveryAdapter implements BotAudioDeliveryPort {

    private final @NonNull ConcurrentSessionRegistry sessionRegistry;

    @Override
    public boolean deliverAudioFrame(CallSessionId sessionId, byte[] pcmData) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        Objects.requireNonNull(pcmData, "pcmData cannot be null");

        if (pcmData.length == 0) {
            return false;
        }

        Optional<WebSocketSession> sessionOpt = sessionRegistry.getSession(sessionId);
        if (sessionOpt.isEmpty() || !sessionOpt.get().isOpen()) {
            log.debug(
                    "Dropped outbound bot audio frame: caller WebSocket absent or closed,"
                            + " callId={}",
                    sessionId);
            return false;
        }

        WebSocketSession callerSession = sessionOpt.get();
        WebSocketMessage message = toBinaryMessage(callerSession, pcmData);
        try {
            boolean emitted = sessionRegistry.emitMessage(sessionId, message);
            if (!emitted) {
                NettyBufferReleaser.release(message);
            }
            return emitted;
        } catch (RuntimeException ex) {
            NettyBufferReleaser.release(message);
            throw ex;
        }
    }

    private static WebSocketMessage toBinaryMessage(WebSocketSession session, byte[] pcmData) {
        return session.binaryMessage(
                factory -> {
                    DataBuffer buffer = factory.allocateBuffer(pcmData.length);
                    try {
                        buffer.write(pcmData);
                        return buffer;
                    } catch (RuntimeException ex) {
                        NettyBufferReleaser.release(buffer);
                        throw ex;
                    }
                });
    }
}
