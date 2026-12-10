/**
 * VoicePulse Web Audio Softphone Client
 *
 * Implements HTML5 microphone capture, AudioWorklet client-side downsampling
 * to 16 kHz Mono Linear PCM, bidirectional binary WebSocket streaming,
 * continuous gapless PCM playback, and real-time telemetry HUD.
 */
class VoicePulseSoftphone {

    constructor() {
        this.ws = null;
        this.audioContext = null;
        this.mediaStream = null;
        this.micSource = null;
        this.workletNode = null;
        this.analyserNode = null;
        this.vuAnimId = null;
        this.pingIntervalId = null;

        this.callStartTime = null;
        this.callTimerId = null;
        this.isMuted = false;
        this.isConnected = false;
        this.terminalState = null;
        this.nextPlaybackTime = 0;
        this.scheduledSources = [];

        this.metrics = {
            packetsSent: 0,
            packetsRecv: 0,
            bytesSent: 0,
            bytesRecv: 0,
            lastPingTimestamp: null,
            latencyMs: null
        };

        this.dom = {
            callIdInput: document.getElementById('call-id-input'),
            btnGenerateId: document.getElementById('btn-generate-id'),
            btnCall: document.getElementById('btn-call'),
            btnCallLabel: document.getElementById('btn-call-label'),
            btnMute: document.getElementById('btn-mute'),
            btnMuteLabel: document.getElementById('btn-mute-label'),
            connectionBadge: document.getElementById('connection-badge'),
            callStateBadge: document.getElementById('call-state-badge'),
            completionBanner: document.getElementById('completion-banner'),
            completionBannerTitle: document.getElementById('completion-banner-title'),
            completionBannerNotes: document.getElementById('completion-banner-notes'),
            vuBar: document.getElementById('vu-meter-bar'),
            vuValue: document.getElementById('vu-level-value'),
            metricDuration: document.getElementById('metric-duration'),
            metricLatency: document.getElementById('metric-latency'),
            metricPacketsSent: document.getElementById('metric-packets-sent'),
            metricPacketsRecv: document.getElementById('metric-packets-recv'),
            metricBytesSent: document.getElementById('metric-bytes-sent'),
            metricBytesRecv: document.getElementById('metric-bytes-recv'),
            liveCaptions: document.getElementById('live-captions'),
            btnClearCaptions: document.getElementById('btn-clear-captions'),
            activityLog: document.getElementById('activity-log'),
            btnClearLog: document.getElementById('btn-clear-log')
        };

        this.bindEvents();
        this.generateRandomCallId();
    }

    bindEvents() {
        this.dom.btnGenerateId.addEventListener('click', () => this.generateRandomCallId());
        this.dom.btnCall.addEventListener('click', () => this.toggleCall());
        this.dom.btnMute.addEventListener('click', () => this.toggleMute());
        this.dom.btnClearLog.addEventListener('click', () => this.clearLog());
        if (this.dom.btnClearCaptions) {
            this.dom.btnClearCaptions.addEventListener('click', () => this.clearCaptions());
        }
    }

    generateRandomCallId() {
        if (this.isConnected) return;
        const uuid = (crypto.randomUUID) ? crypto.randomUUID() : this.fallbackUUID();
        this.dom.callIdInput.value = uuid;
    }

    fallbackUUID() {
        return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, function (c) {
            const r = (Math.random() * 16) | 0;
            const v = c === 'x' ? r : (r & 0x3) | 0x8;
            return v.toString(16);
        });
    }

    log(message, type = 'info') {
        const entry = document.createElement('div');
        entry.className = `log-entry log-${type}`;
        const time = new Date().toISOString().substring(11, 19);
        entry.textContent = `[${time}] ${message}`;
        this.dom.activityLog.appendChild(entry);
        this.dom.activityLog.scrollTop = this.dom.activityLog.scrollHeight;
    }

    clearLog() {
        this.dom.activityLog.innerHTML = '';
        this.log('Activity log cleared.', 'info');
    }

    setConnectionState(state) {
        this.dom.connectionBadge.className = 'badge';
        switch (state) {
            case 'DISCONNECTED':
                this.dom.connectionBadge.classList.add('badge-disconnected');
                this.dom.connectionBadge.textContent = 'DISCONNECTED';
                this.dom.btnCall.classList.remove('active-call');
                this.dom.btnCallLabel.textContent = 'Start Call';
                this.dom.btnMute.disabled = true;
                this.dom.callIdInput.disabled = false;
                this.dom.btnGenerateId.disabled = false;
                break;
            case 'CONNECTING':
                this.dom.connectionBadge.classList.add('badge-connecting');
                this.dom.connectionBadge.textContent = 'CONNECTING';
                this.dom.btnCallLabel.textContent = 'Connecting...';
                this.dom.callIdInput.disabled = true;
                this.dom.btnGenerateId.disabled = true;
                break;
            case 'STREAMING':
                this.dom.connectionBadge.classList.add('badge-streaming');
                this.dom.connectionBadge.textContent = 'STREAMING';
                this.dom.btnCall.classList.add('active-call');
                this.dom.btnCallLabel.textContent = 'End Call';
                this.dom.btnMute.disabled = false;
                this.dom.callIdInput.disabled = true;
                this.dom.btnGenerateId.disabled = true;
                break;
        }
    }

    async toggleCall() {
        if (this.isConnected) {
            await this.disconnectCall('Call ended by user.');
        } else {
            await this.connectCall();
        }
    }

    async connectCall() {
        const callId = this.dom.callIdInput.value.trim();
        if (!callId) {
            this.log('Invalid Call Session ID: cannot be blank.', 'error');
            return;
        }

        this.terminalState = null;
        this.hideCompletionBanner();
        this.setConnectionState('CONNECTING');
        this.log(`Initiating call session ${callId}...`, 'info');

        try {
            // 1. Construct and resume AudioContext synchronously inside user-gesture turn
            // before awaiting getUserMedia() so Safari/WebKit preserves playback activation.
            const AudioContextClass = window.AudioContext || window.webkitAudioContext;
            if (!AudioContextClass) {
                throw new Error('Web Audio API is not supported in this browser.');
            }
            this.audioContext = new AudioContextClass({ latencyHint: 'interactive' });
            this.audioContext.onstatechange = () => {
                if (
                    this.audioContext &&
                    (this.audioContext.state === 'suspended' || this.audioContext.state === 'interrupted') &&
                    this.isConnected
                ) {
                    this.audioContext.resume().catch(() => {});
                }
            };
            const initialResumePromise =
                (this.audioContext.state === 'suspended' || this.audioContext.state === 'interrupted')
                    ? this.audioContext.resume().catch(() => {})
                    : Promise.resolve();

            // 2. Capture Microphone (triggers hardware sample rate negotiation on macOS/Bluetooth)
            this.log('Requesting microphone permission...', 'info');
            this.mediaStream = await navigator.mediaDevices.getUserMedia({
                audio: {
                    channelCount: 1,
                    echoCancellation: true,
                    noiseSuppression: true,
                    autoGainControl: true
                }
            });

            await initialResumePromise;
            if (this.audioContext.state === 'suspended' || this.audioContext.state === 'interrupted') {
                await this.audioContext.resume();
            }

            this.log(`Microphone access granted. Host sample rate: ${this.audioContext.sampleRate} Hz.`, 'success');

            // 3. Load AudioWorklet Processor for 16 kHz Linear PCM downsampling
            await this.audioContext.audioWorklet.addModule('audio-processor.worklet.js');
            this.log('AudioWorklet module loaded: linear-pcm16-downsampler-processor.', 'info');

            // 4. Configure AudioWorkletNode and wire handlers prior to connecting audio graph
            this.micSource = this.audioContext.createMediaStreamSource(this.mediaStream);
            this.workletNode = new AudioWorkletNode(
                this.audioContext,
                'linear-pcm16-downsampler-processor',
                {
                    numberOfInputs: 1,
                    numberOfOutputs: 1,
                    outputChannelCount: [1]
                }
            );
            this.workletNode.onprocessorerror = (event) => {
                const details = (event && event.message) ? event.message : 'AudioWorklet processor error';
                this.log(`AudioWorklet processor error: ${details}`, 'error');
            };
            this.workletNode.port.onmessage = (event) => {
                if (event.data && event.data.type === 'pcm' && this.isConnected && this.ws && this.ws.readyState === WebSocket.OPEN) {
                    const chunkBuffer = event.data.buffer;
                    this.ws.send(chunkBuffer);
                    this.metrics.packetsSent++;
                    this.metrics.bytesSent += chunkBuffer.byteLength;
                    this.updateTelemetryDom();
                }
            };

            // Setup AnalyserNode for visual VU meter
            this.analyserNode = this.audioContext.createAnalyser();
            this.analyserNode.fftSize = 256;
            this.analyserNode.smoothingTimeConstant = 0.3;

            // Connect worklet directly to destination (worklet zero-fills outputs[0] to prevent
            // both mic loopback and Chromium zero-gain silence-culling).
            this.micSource.connect(this.workletNode);
            this.workletNode.connect(this.audioContext.destination);
            this.micSource.connect(this.analyserNode);

            // 5. Connect WebSocket to Edge Gateway
            const protocol = (window.location.protocol === 'https:') ? 'wss:' : 'ws:';
            const wsUrl = `${protocol}//${window.location.host}/ws/calls/${callId}/audio`;
            this.log(`Connecting WebSocket to ${wsUrl}...`, 'info');

            this.ws = new WebSocket(wsUrl);
            this.ws.binaryType = 'arraybuffer';

            this.ws.onopen = () => {
                this.isConnected = true;
                this.setConnectionState('STREAMING');
                this.setCallTurnState('CONNECTED');
                this.startDurationTimer();
                this.startVuMeter();
                this.startPingProbe();
                this.log(`WebSocket connected! Real-time audio streaming active.`, 'success');
            };

            this.ws.onmessage = (event) => {
                if (event.data instanceof ArrayBuffer) {
                    this.handleInboundAudio(event.data);
                } else if (typeof event.data === 'string') {
                    this.handleControlMessage(event.data);
                }
            };

            this.ws.onerror = (err) => {
                this.log(`WebSocket error encountered.`, 'error');
            };

            this.ws.onclose = (event) => {
                this.log(`WebSocket closed (code: ${event.code}, reason: "${event.reason || 'None'}").`, 'warn');
                this.cleanup();
            };

        } catch (err) {
            this.log(`Failed to start call: ${err.message}`, 'error');
            this.cleanup();
        }
    }

    handleInboundAudio(arrayBuffer) {
        this.metrics.packetsRecv++;
        this.metrics.bytesRecv += arrayBuffer.byteLength;
        this.updateTelemetryDom();

        if (!arrayBuffer || arrayBuffer.byteLength < 2) {
            return;
        }

        if (!this.audioContext || this.audioContext.state === 'closed') {
            return;
        }

        if (this.audioContext.state === 'suspended' || this.audioContext.state === 'interrupted') {
            this.audioContext.resume().catch(() => {});
        }

        // Convert 16-bit signed Linear PCM to Float32
        const int16Array = new Int16Array(arrayBuffer);
        const float32Array = new Float32Array(int16Array.length);
        for (let i = 0; i < int16Array.length; i++) {
            float32Array[i] = int16Array[i] / 32768.0;
        }

        // Continuous scheduling on Web Audio Context
        const audioBuffer = this.audioContext.createBuffer(1, float32Array.length, 16000);
        audioBuffer.copyToChannel(float32Array, 0);

        const source = this.audioContext.createBufferSource();
        source.buffer = audioBuffer;
        source.connect(this.audioContext.destination);

        const now = this.audioContext.currentTime;
        if (this.nextPlaybackTime < now) {
            this.nextPlaybackTime = now + 0.025; // 25ms jitter buffer
        }

        this.scheduledSources.push(source);
        source.onended = () => {
            const idx = this.scheduledSources.indexOf(source);
            if (idx !== -1) {
                this.scheduledSources.splice(idx, 1);
            }
            try {
                source.disconnect();
            } catch (e) {
                // Ignore disconnect error
            }
        };

        source.start(this.nextPlaybackTime);
        this.nextPlaybackTime += audioBuffer.duration;
    }

    handleControlMessage(data) {
        try {
            const msg = JSON.parse(data);
            if (msg.op === 'INTERRUPT' || msg.type === 'OP_INTERRUPT') {
                this.handleInterrupt();
                return;
            }
            switch (msg.type) {
                case 'CALL_STATE':
                    this.setCallTurnState(msg.state || 'ACTIVE');
                    this.log(`Call state transitioned: ${msg.state || 'ACTIVE'}`, 'info');
                    break;
                case 'BOT_TRANSCRIPT':
                    this.appendCaption('BOT', msg.text, msg.timestamp);
                    break;
                case 'USER_TRANSCRIPT':
                    this.appendCaption('CALLER', msg.text, msg.timestamp);
                    break;
                case 'HANDOFF_QUEUED': {
                    const queuedText = msg.text || 'All operators are busy. Please hold.';
                    this.setCallTurnState(msg.state || 'QUEUED');
                    this.appendCaption('SYSTEM', queuedText, msg.timestamp);
                    this.log(queuedText, 'info');
                    window.FeedbackTones.queued(this.audioContext);
                    break;
                }
                case 'HANDOFF_CONNECTED': {
                    const handoffState = msg.state || 'HANDOFF_CONNECTED';
                    const handoffText = msg.text || `Connected to operator ${msg.speaker || ''}`.trim();
                    this.setCallTurnState(handoffState);
                    this.appendCaption('SYSTEM', handoffText, msg.timestamp);
                    this.log(handoffText, 'success');
                    break;
                }
                case 'HANDOFF_COMPLETED': {
                    const completedState = msg.state || 'COMPLETED';
                    const completedNotes = msg.text || 'Operator handoff completed.';
                    this.terminalState = completedState;
                    this.setCallTurnState(completedState);
                    this.showCompletionBanner(msg.speaker, completedNotes);
                    this.appendCaption('SYSTEM', completedNotes, msg.timestamp);
                    this.log(`Handoff completed: ${completedNotes}`, 'success');
                    this.stopScheduledPlayback();
                    const chimeMs = window.FeedbackTones.completed(this.audioContext);
                    setTimeout(() => {
                        if (this.ws && this.ws.readyState === WebSocket.OPEN) {
                            this.ws.close(1000, 'Handoff completed');
                        }
                    }, Math.max(chimeMs, 0));
                    break;
                }
                case 'PONG': {
                    if (typeof msg.ts === 'number' && Number.isFinite(msg.ts)) {
                        this.metrics.latencyMs = Math.max(0, Math.round(performance.now() - msg.ts));
                        this.updateTelemetryDom();
                    }
                    break;
                }
                default:
                    break;
            }
        } catch (e) {
            if (typeof data === 'string' && data.trim() === 'OP_INTERRUPT') {
                this.handleInterrupt();
            }
        }
    }

    setCallTurnState(state) {
        if (!this.dom.callStateBadge) return;
        const normalized = String(state || 'IDLE').trim().toUpperCase();
        this.dom.callStateBadge.className = 'badge badge-call-state';
        if (
            normalized === 'HANDOFF_CONNECTED'
            || normalized === 'QUEUED'
            || normalized === 'TRANSFERRED'
            || normalized === 'COMPLETED'
        ) {
            this.dom.callStateBadge.classList.add('badge-state-handoff');
        } else if (normalized !== 'IDLE' && normalized !== 'TERMINATED') {
            this.dom.callStateBadge.classList.add('badge-state-active');
        }
        this.dom.callStateBadge.textContent = normalized;
    }

    showCompletionBanner(operatorId, notes) {
        if (!this.dom.completionBanner) return;
        if (this.dom.completionBannerTitle) {
            this.dom.completionBannerTitle.textContent = operatorId
                ? `Handoff Completed by ${operatorId}`
                : 'Operator Handoff Completed';
        }
        if (this.dom.completionBannerNotes) {
            this.dom.completionBannerNotes.textContent =
                notes || 'Your disruption case has been resolved by our support team.';
        }
        this.dom.completionBanner.classList.remove('hidden');
    }

    hideCompletionBanner() {
        if (this.dom.completionBanner) {
            this.dom.completionBanner.classList.add('hidden');
        }
    }

    appendCaption(speaker, text, timestamp) {
        if (!this.dom.liveCaptions || !text) return;
        const placeholder = this.dom.liveCaptions.querySelector('.caption-placeholder');
        if (placeholder) {
            placeholder.remove();
        }

        const normalizedSpeaker = String(speaker || 'SYSTEM').toUpperCase();
        const row = document.createElement('div');
        row.className = `caption-row caption-${normalizedSpeaker.toLowerCase()}`;

        const speakerSpan = document.createElement('span');
        speakerSpan.className = 'caption-speaker';
        speakerSpan.textContent = normalizedSpeaker;

        const textSpan = document.createElement('span');
        textSpan.className = 'caption-text';
        textSpan.textContent = String(text);

        const timeSpan = document.createElement('span');
        timeSpan.className = 'caption-time';
        const parsedTime = timestamp ? new Date(timestamp) : new Date();
        const isoTime = Number.isNaN(parsedTime.getTime())
            ? new Date().toISOString()
            : parsedTime.toISOString();
        timeSpan.textContent = isoTime.substring(11, 19);

        row.appendChild(speakerSpan);
        row.appendChild(textSpan);
        row.appendChild(timeSpan);

        this.dom.liveCaptions.appendChild(row);
        this.dom.liveCaptions.scrollTop = this.dom.liveCaptions.scrollHeight;
    }

    clearCaptions() {
        if (!this.dom.liveCaptions) return;
        this.dom.liveCaptions.textContent = '';
        const placeholder = document.createElement('div');
        placeholder.className = 'caption-placeholder';
        placeholder.textContent = 'Live caller and AI triage captions will appear here once the call starts.';
        this.dom.liveCaptions.appendChild(placeholder);
    }

    stopScheduledPlayback() {
        if (this.scheduledSources && this.scheduledSources.length > 0) {
            const sourcesToStop = this.scheduledSources.slice();
            this.scheduledSources = [];
            for (const source of sourcesToStop) {
                try {
                    source.onended = null;
                    source.stop();
                } catch (e) {
                    // Ignore if already stopped or not started
                }
                try {
                    source.disconnect();
                } catch (e) {
                    // Ignore disconnect error
                }
            }
        }
    }

    handleInterrupt() {
        this.stopScheduledPlayback();
        if (this.audioContext && this.audioContext.state !== 'closed') {
            this.nextPlaybackTime = this.audioContext.currentTime;
        } else {
            this.nextPlaybackTime = 0;
        }
        this.log('Barge-in interrupt received: local playback buffer flushed.', 'warn');
    }

    toggleMute() {
        if (!this.isConnected || !this.mediaStream) return;
        this.isMuted = !this.isMuted;

        // Mute audio track
        this.mediaStream.getAudioTracks().forEach(track => {
            track.enabled = !this.isMuted;
        });

        // Notify worklet
        if (this.workletNode) {
            this.workletNode.port.postMessage({ type: 'mute', value: this.isMuted });
        }

        if (this.isMuted) {
            this.dom.btnMute.classList.add('active-mute');
            this.dom.btnMute.setAttribute('aria-pressed', 'true');
            this.dom.btnMuteLabel.textContent = 'Unmute Mic';
            this.log('Microphone muted.', 'warn');
        } else {
            this.dom.btnMute.classList.remove('active-mute');
            this.dom.btnMute.setAttribute('aria-pressed', 'false');
            this.dom.btnMuteLabel.textContent = 'Mute Mic';
            this.log('Microphone unmuted.', 'info');
        }
    }

    startVuMeter() {
        if (!this.analyserNode) return;
        const dataArray = new Uint8Array(this.analyserNode.frequencyBinCount);

        const updateVu = () => {
            if (!this.isConnected) {
                this.dom.vuBar.style.width = '0%';
                this.dom.vuValue.textContent = '0%';
                return;
            }

            this.analyserNode.getByteTimeDomainData(dataArray);

            // Calculate Root Mean Square (RMS)
            let sum = 0;
            for (let i = 0; i < dataArray.length; i++) {
                const norm = (dataArray[i] - 128) / 128;
                sum += norm * norm;
            }
            const rms = Math.sqrt(sum / dataArray.length);
            const percent = Math.min(100, Math.round(rms * 250));

            this.dom.vuBar.style.width = `${percent}%`;
            this.dom.vuValue.textContent = `${percent}%`;
            this.dom.vuBar.setAttribute('aria-valuenow', percent);

            this.vuAnimId = requestAnimationFrame(updateVu);
        };

        this.vuAnimId = requestAnimationFrame(updateVu);
    }

    startPingProbe() {
        this.stopPingProbe();
        this.sendPingProbe();
        this.pingIntervalId = setInterval(() => {
            this.sendPingProbe();
        }, 1000);
    }

    stopPingProbe() {
        if (this.pingIntervalId) {
            clearInterval(this.pingIntervalId);
            this.pingIntervalId = null;
        }
    }

    sendPingProbe() {
        if (!this.isConnected || !this.ws || this.ws.readyState !== WebSocket.OPEN) {
            return;
        }
        const ts = performance.now();
        this.metrics.lastPingTimestamp = ts;
        this.ws.send(JSON.stringify({ type: 'PING', ts }));
    }

    startDurationTimer() {
        this.callStartTime = Date.now();
        this.callTimerId = setInterval(() => {
            if (!this.isConnected) return;
            const elapsedSeconds = Math.floor((Date.now() - this.callStartTime) / 1000);
            const mins = String(Math.floor(elapsedSeconds / 60)).padStart(2, '0');
            const secs = String(elapsedSeconds % 60).padStart(2, '0');
            this.dom.metricDuration.textContent = `${mins}:${secs}`;
        }, 1000);
    }

    updateTelemetryDom() {
        this.dom.metricPacketsSent.textContent = this.metrics.packetsSent.toLocaleString();
        this.dom.metricPacketsRecv.textContent = this.metrics.packetsRecv.toLocaleString();
        this.dom.metricBytesSent.textContent = `${(this.metrics.bytesSent / 1024).toFixed(1)} KB`;
        this.dom.metricBytesRecv.textContent = `${(this.metrics.bytesRecv / 1024).toFixed(1)} KB`;
        if (this.metrics.latencyMs !== null) {
            this.dom.metricLatency.textContent = `${this.metrics.latencyMs} ms`;
        }
    }

    async disconnectCall(reason = 'Disconnected') {
        this.terminalState = null;
        this.log(reason, 'info');
        if (this.ws) {
            this.ws.close(1000, 'User hung up');
            this.ws = null;
        }
        this.cleanup();
    }

    cleanup() {
        this.isConnected = false;
        this.setConnectionState('DISCONNECTED');
        this.setCallTurnState(this.terminalState || 'IDLE');

        if (this.callTimerId) {
            clearInterval(this.callTimerId);
            this.callTimerId = null;
        }

        if (this.vuAnimId) {
            cancelAnimationFrame(this.vuAnimId);
            this.vuAnimId = null;
        }

        this.stopPingProbe();
        this.metrics.lastPingTimestamp = null;
        this.metrics.latencyMs = null;
        if (this.dom.metricLatency) {
            this.dom.metricLatency.textContent = '-- ms';
        }

        if (this.micSource) {
            try {
                this.micSource.disconnect();
            } catch (e) {
                // Ignore disconnect error
            }
            this.micSource = null;
        }

        if (this.mediaStream) {
            this.mediaStream.getTracks().forEach(track => track.stop());
            this.mediaStream = null;
        }

        if (this.workletNode) {
            this.workletNode.onprocessorerror = null;
            this.workletNode.port.onmessage = null;
            this.workletNode.disconnect();
            this.workletNode = null;
        }

        if (this.analyserNode) {
            this.analyserNode.disconnect();
            this.analyserNode = null;
        }

        this.stopScheduledPlayback();

        if (this.audioContext && this.audioContext.state !== 'closed') {
            this.audioContext.close();
            this.audioContext = null;
        }

        this.dom.vuBar.style.width = '0%';
        this.dom.vuValue.textContent = '0%';
        this.nextPlaybackTime = 0;
        this.isMuted = false;
        this.dom.btnMute.classList.remove('active-mute');
        this.dom.btnMute.setAttribute('aria-pressed', 'false');
        this.dom.btnMuteLabel.textContent = 'Mute Mic';
    }
}

// Instantiate on DOM load
window.addEventListener('DOMContentLoaded', () => {
    window.voicePulseSoftphone = new VoicePulseSoftphone();
});
