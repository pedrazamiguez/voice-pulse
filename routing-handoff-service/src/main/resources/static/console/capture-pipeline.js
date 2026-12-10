/**
 * VoicePulse Capture Pipeline
 *
 * Owns microphone capture for the browser softphone and the operator console:
 *   getUserMedia -> dedicated capture AudioContext -> AudioWorklet (16 kHz PCM) -> onPcm()
 *
 * The capture AudioContext is created only AFTER getUserMedia() resolves so that it binds to the
 * already-negotiated microphone hardware route (macOS CoreAudio / Bluetooth HFP cold start). The
 * playback AudioContext stays with the caller and is created inside the click gesture.
 *
 * An outbound-stall watchdog rebuilds the capture graph (first reusing the stream, then
 * re-acquiring getUserMedia) when no PCM chunk was produced while the transport is open.
 *
 * NOTE: identical copies live in edge-gateway-service (softphone/) and routing-handoff-service
 * (console/); CapturePipelineAssetSyncTest keeps them byte-identical.
 */
class CapturePipeline {

    constructor({
        audioContextFactory,
        getUserMedia,
        log,
        onPcm,
        isTransportOpen,
        stallTimeoutMs = 1500,
        maxRecoveries = 3,
        onMetrics = null,
        workletNodeFactory = null,
        workletUrl = 'audio-processor.worklet.js',
        constraints = {
            audio: {
                channelCount: 1,
                echoCancellation: true,
                noiseSuppression: true,
                autoGainControl: true
            }
        },
        setTimeoutFn = (fn, ms) => setTimeout(fn, ms),
        clearTimeoutFn = (id) => clearTimeout(id)
    }) {
        this.audioContextFactory = audioContextFactory;
        this.getUserMedia = getUserMedia;
        this.logFn = log || (() => {});
        this.onPcm = onPcm;
        this.isTransportOpen = isTransportOpen || (() => true);
        this.stallTimeoutMs = stallTimeoutMs;
        this.maxRecoveries = maxRecoveries;
        this.onMetrics = onMetrics;
        this.workletNodeFactory = workletNodeFactory
            || ((ctx) => new AudioWorkletNode(ctx, 'linear-pcm16-downsampler-processor', {
                numberOfInputs: 1,
                numberOfOutputs: 1,
                outputChannelCount: [1]
            }));
        this.workletUrl = workletUrl;
        this.constraints = constraints;
        this.setTimeoutFn = setTimeoutFn;
        this.clearTimeoutFn = clearTimeoutFn;

        this.mediaStream = null;
        this.captureContext = null;
        this.micSource = null;
        this.workletNode = null;
        this.analyserNode = null;
        this.watchdogTimer = null;
        this.generation = 0;
        this.pcmSinceBuild = 0;
        this.recoveries = 0;
        this.muted = false;
        this.stopped = false;
        this.trackListenerTarget = null;
    }

    get analyser() {
        return this.analyserNode;
    }

    log(message, level = 'info') {
        this.logFn(message, level);
    }

    /** Acquires the microphone, then builds the capture graph on a fresh AudioContext. */
    async start() {
        this.stopped = false;
        this.recoveries = 0;
        await this.acquireStream();
        await this.buildGraph();
    }

    async acquireStream() {
        this.releaseStream();
        this.mediaStream = await this.getUserMedia(this.constraints);
        this.applyMuteToTrack();
        this.logTrackState('Microphone track acquired');
        this.bindTrackEvents();
    }

    logTrackState(prefix) {
        const track = this.firstTrack();
        if (!track) {
            this.log(`${prefix}: no audio track available.`, 'error');
            return;
        }
        const settings = (typeof track.getSettings === 'function') ? track.getSettings() : {};
        this.log(
            `${prefix}: readyState=${track.readyState} muted=${track.muted} `
            + `sampleRate=${settings.sampleRate ?? 'n/a'} channels=${settings.channelCount ?? 'n/a'}.`,
            track.readyState === 'live' ? 'info' : 'warn');
    }

    firstTrack() {
        return this.mediaStream && this.mediaStream.getAudioTracks
            ? this.mediaStream.getAudioTracks()[0] || null
            : null;
    }

    bindTrackEvents() {
        const track = this.firstTrack();
        if (!track || typeof track.addEventListener !== 'function') return;
        this.trackListenerTarget = track;
        track.addEventListener('mute', () => this.log('Microphone track reported muted (no signal from hardware).', 'warn'));
        track.addEventListener('unmute', () => this.log('Microphone track unmuted (signal resumed).', 'info'));
        track.addEventListener('ended', () => this.log('Microphone track ended unexpectedly.', 'error'));
    }

    unbindTrackEvents() {
        const track = this.trackListenerTarget;
        if (track && typeof track.removeEventListener === 'function') {
            ['mute', 'unmute', 'ended'].forEach((name) => track.removeEventListener(name));
        }
        this.trackListenerTarget = null;
    }

    async buildGraph() {
        const generation = ++this.generation;
        this.pcmSinceBuild = 0;

        const ctx = this.audioContextFactory();
        this.captureContext = ctx;
        ctx.onstatechange = () => {
            this.log(`Capture AudioContext state: ${ctx.state}.`, ctx.state === 'running' ? 'info' : 'warn');
            if (!this.stopped && (ctx.state === 'suspended' || ctx.state === 'interrupted')) {
                ctx.resume().catch(() => {});
            }
        };
        if (ctx.state === 'suspended' || ctx.state === 'interrupted') {
            await ctx.resume();
        }
        this.log(`Capture AudioContext ready: state=${ctx.state} sampleRate=${ctx.sampleRate} Hz.`, 'info');

        await ctx.audioWorklet.addModule(this.workletUrl);
        if (generation !== this.generation || this.stopped) return;

        this.micSource = ctx.createMediaStreamSource(this.mediaStream);
        const node = this.workletNodeFactory(ctx);
        this.workletNode = node;
        node.onprocessorerror = (event) => {
            const details = (event && event.message) ? event.message : 'AudioWorklet processor error';
            this.log(`AudioWorklet processor error: ${details}`, 'error');
        };
        node.port.onmessage = (event) => this.handleWorkletMessage(generation, event.data);
        if (this.muted) {
            node.port.postMessage({ type: 'mute', value: true });
        }

        this.analyserNode = ctx.createAnalyser();
        this.analyserNode.fftSize = 256;
        this.analyserNode.smoothingTimeConstant = 0.3;

        // Worklet zero-fills outputs[0] (no mic loopback) and stays attached to the destination so
        // Chromium never silence-culls the capture branch.
        this.micSource.connect(node);
        node.connect(ctx.destination);
        this.micSource.connect(this.analyserNode);
    }

    handleWorkletMessage(generation, data) {
        if (!data || generation !== this.generation || this.stopped) return;
        switch (data.type) {
            case 'pcm':
                this.pcmSinceBuild++;
                this.onPcm(data.buffer);
                break;
            case 'ready':
                this.log(`AudioWorklet ready (sampleRate=${data.sampleRate} Hz).`, 'success');
                this.emitMetrics(data);
                break;
            case 'stats': {
                const level = (data.processCalls > 0 && data.chunksEmitted === 0) ? 'warn' : 'info';
                this.log(
                    `AudioWorklet stats: processCalls=${data.processCalls} `
                    + `emptyInputCalls=${data.emptyInputCalls} chunksEmitted=${data.chunksEmitted}.`,
                    level);
                this.emitMetrics(data);
                break;
            }
            default:
                break;
        }
    }

    emitMetrics(data) {
        if (typeof this.onMetrics === 'function') {
            this.onMetrics(data);
        }
    }

    /** Starts (or restarts) the outbound-stall watchdog. Call once the transport is open. */
    armWatchdog() {
        this.disarmWatchdog();
        if (this.stopped) return;
        this.watchdogTimer = this.setTimeoutFn(() => this.onWatchdog(), this.stallTimeoutMs);
    }

    disarmWatchdog() {
        if (this.watchdogTimer !== null) {
            this.clearTimeoutFn(this.watchdogTimer);
            this.watchdogTimer = null;
        }
    }

    async onWatchdog() {
        this.watchdogTimer = null;
        if (this.stopped) return;
        if (this.pcmSinceBuild > 0) {
            return; // healthy: PCM is flowing, nothing to supervise
        }
        if (this.muted || !this.isTransportOpen()) {
            this.armWatchdog(); // inert while muted / transport closed; keep supervising
            return;
        }
        if (this.recoveries >= this.maxRecoveries) {
            this.log(
                `Outbound capture stalled; giving up after ${this.maxRecoveries} recovery attempts. `
                + 'End the call and start again.', 'error');
            return;
        }

        this.recoveries++;
        const track = this.firstTrack();
        const reacquire = this.recoveries >= 2 || !track || track.readyState !== 'live';
        this.log(
            `Outbound capture stall detected (no PCM in ${this.stallTimeoutMs} ms). Recovery `
            + `${this.recoveries}/${this.maxRecoveries}: rebuilding capture pipeline`
            + `${reacquire ? ' and re-acquiring microphone' : ''}.`, 'warn');
        try {
            this.teardownGraph();
            if (reacquire) {
                await this.acquireStream();
            }
            if (this.stopped) {
                this.releaseStream();
                return;
            }
            await this.buildGraph();
        } catch (err) {
            this.log(`Capture recovery failed: ${err.message}`, 'error');
        }
        this.armWatchdog();
    }

    setMuted(muted) {
        this.muted = !!muted;
        this.applyMuteToTrack();
        if (this.workletNode) {
            this.workletNode.port.postMessage({ type: 'mute', value: this.muted });
        }
    }

    applyMuteToTrack() {
        if (this.mediaStream && this.mediaStream.getAudioTracks) {
            this.mediaStream.getAudioTracks().forEach((track) => {
                track.enabled = !this.muted;
            });
        }
    }

    teardownGraph() {
        this.generation++;
        if (this.micSource) {
            try { this.micSource.disconnect(); } catch (e) { /* ignore */ }
            this.micSource = null;
        }
        if (this.workletNode) {
            this.workletNode.onprocessorerror = null;
            this.workletNode.port.onmessage = null;
            try { this.workletNode.disconnect(); } catch (e) { /* ignore */ }
            this.workletNode = null;
        }
        if (this.analyserNode) {
            try { this.analyserNode.disconnect(); } catch (e) { /* ignore */ }
            this.analyserNode = null;
        }
        if (this.captureContext) {
            const ctx = this.captureContext;
            this.captureContext = null;
            ctx.onstatechange = null;
            if (ctx.state !== 'closed') {
                Promise.resolve(ctx.close()).catch(() => {});
            }
        }
    }

    releaseStream() {
        this.unbindTrackEvents();
        if (this.mediaStream) {
            this.mediaStream.getTracks().forEach((track) => track.stop());
            this.mediaStream = null;
        }
    }

    stop() {
        this.stopped = true;
        this.disarmWatchdog();
        this.teardownGraph();
        this.releaseStream();
    }
}

if (typeof module !== 'undefined' && module.exports) {
    module.exports = { CapturePipeline };
}
