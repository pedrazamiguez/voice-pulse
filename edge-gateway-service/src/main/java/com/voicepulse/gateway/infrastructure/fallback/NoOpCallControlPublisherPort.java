package com.voicepulse.gateway.infrastructure.fallback;

import com.voicepulse.gateway.domain.ports.outbound.CallControlPublisherPort;
import com.voicepulse.shared.event.CallStarted;
import com.voicepulse.shared.event.CallTerminated;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

/**
 * GoF Null Object Pattern fallback for {@link CallControlPublisherPort} active when no concrete
 * control signaling publisher (e.g. Kafka) is enabled in the application context.
 */
@Slf4j
@Fallback
@Component
public class NoOpCallControlPublisherPort implements CallControlPublisherPort {

    @Override
    public void publishCallStarted(CallStarted event) {
        Objects.requireNonNull(event, "event cannot be null");
        log.debug(
                "NoOp CallControlPublisherPort ignoring CallStarted: callId={}, seq={}",
                event.callId(),
                event.sequenceNumber());
    }

    @Override
    public void publishCallTerminated(CallTerminated event) {
        Objects.requireNonNull(event, "event cannot be null");
        log.debug(
                "NoOp CallControlPublisherPort ignoring CallTerminated: callId={}, seq={},"
                        + " reason={}",
                event.callId(),
                event.sequenceNumber(),
                event.reason());
    }
}
