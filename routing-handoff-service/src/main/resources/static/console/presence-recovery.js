/**
 * Operator presence recovery helper. Handles PRESENCE_EXPIRED frames emitted when a heartbeat finds
 * the Redis presence evicted, re-registering the operator so UI state and Redis never diverge.
 */
window.PresenceRecovery = {
    async handleExpired(consoleClient, msg) {
        consoleClient.log(
            `Presence expired on server (${msg.reason || 'unknown'}); re-registering as AVAILABLE.`,
            'warn'
        );
        if (consoleClient.dom.heartbeatIndicator) {
            consoleClient.dom.heartbeatIndicator.className = 'heartbeat-dot';
            consoleClient.dom.heartbeatIndicator.textContent = 'Presence expired - recovering';
        }
        await consoleClient.updatePresence('AVAILABLE');
    }
};
