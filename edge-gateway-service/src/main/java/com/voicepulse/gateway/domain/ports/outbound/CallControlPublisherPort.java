package com.voicepulse.gateway.domain.ports.outbound;

import com.voicepulse.shared.event.CallStarted;
import com.voicepulse.shared.event.CallTerminated;

/**
 * Outbound domain port for publishing call lifecycle control signaling events ({@link CallStarted}
 * and {@link CallTerminated}) to downstream conversational processors.
 */
public interface CallControlPublisherPort {

    /**
     * Publishes a call started event when a caller WebSocket session opens.
     *
     * @param event call started lifecycle event
     */
    void publishCallStarted(CallStarted event);

    /**
     * Publishes a call terminated event when a caller WebSocket session closes.
     *
     * @param event call terminated lifecycle event
     */
    void publishCallTerminated(CallTerminated event);
}
