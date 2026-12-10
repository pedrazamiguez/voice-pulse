'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');

const { CapturePipeline } = require(
    path.join(__dirname, '../../main/resources/static/softphone/capture-pipeline.js'));

/** Manual scheduler so watchdog timing is deterministic. */
class FakeClock {
    constructor() {
        this.nextId = 1;
        this.timers = new Map();
    }
    setTimeout(fn, ms) {
        const id = this.nextId++;
        this.timers.set(id, { fn, ms });
        return id;
    }
    clearTimeout(id) {
        this.timers.delete(id);
    }
    get pending() {
        return this.timers.size;
    }
    async fireAll() {
        const due = Array.from(this.timers.entries());
        this.timers.clear();
        for (const [, t] of due) {
            await t.fn();
        }
    }
}

class FakePort {
    constructor() {
        this.onmessage = null;
        this.posted = [];
    }
    postMessage(msg) {
        this.posted.push(msg);
    }
    emit(data) {
        if (this.onmessage) this.onmessage({ data });
    }
}

class FakeTrack {
    constructor() {
        this.readyState = 'live';
        this.muted = false;
        this.enabled = true;
        this.listeners = {};
        this.stopped = false;
    }
    getSettings() {
        return { sampleRate: 48000, channelCount: 1, deviceId: 'fake' };
    }
    addEventListener(name, fn) {
        this.listeners[name] = fn;
    }
    removeEventListener(name) {
        delete this.listeners[name];
    }
    stop() {
        this.stopped = true;
        this.readyState = 'ended';
    }
}

class FakeStream {
    constructor() {
        this.track = new FakeTrack();
    }
    getAudioTracks() {
        return [this.track];
    }
    getTracks() {
        return [this.track];
    }
}

function createHarness(overrides = {}) {
    const events = [];
    const clock = new FakeClock();
    const contexts = [];
    const nodes = [];
    const streams = [];
    const logs = [];
    const pcm = [];
    const harness = { events, clock, contexts, nodes, streams, logs, pcm, transportOpen: true };

    const pipeline = new CapturePipeline({
        audioContextFactory: () => {
            events.push('context');
            const ctx = {
                state: 'running',
                sampleRate: 48000,
                closed: false,
                destination: {},
                audioWorklet: { addModule: async () => events.push('addModule') },
                createMediaStreamSource: () => ({ connect() {}, disconnect() {} }),
                createAnalyser: () => ({ connect() {}, disconnect() {}, fftSize: 0 }),
                resume: async () => {},
                close: async () => {
                    ctx.closed = true;
                    ctx.state = 'closed';
                },
            };
            contexts.push(ctx);
            return ctx;
        },
        workletNodeFactory: () => {
            const node = { port: new FakePort(), connect() {}, disconnect() {}, onprocessorerror: null };
            nodes.push(node);
            return node;
        },
        getUserMedia: async () => {
            events.push('getUserMedia');
            const stream = new FakeStream();
            streams.push(stream);
            return stream;
        },
        log: (message, level) => logs.push({ message, level: level || 'info' }),
        onPcm: (buffer) => pcm.push(buffer),
        isTransportOpen: () => harness.transportOpen,
        setTimeoutFn: (fn, ms) => clock.setTimeout(fn, ms),
        clearTimeoutFn: (id) => clock.clearTimeout(id),
        stallTimeoutMs: 1500,
        maxRecoveries: 3,
        ...overrides,
    });
    harness.pipeline = pipeline;
    return harness;
}

const pcmChunk = () => ({ type: 'pcm', buffer: new ArrayBuffer(640), sampleRate: 16000, samples: 320 });
const hasLog = (h, fragment, level) =>
    h.logs.some((l) => l.message.includes(fragment) && (!level || l.level === level));

test('capture context is created only after getUserMedia resolves', async () => {
    const h = createHarness();
    await h.pipeline.start();
    assert.deepEqual(h.events.slice(0, 2), ['getUserMedia', 'context']);
    assert.equal(h.contexts.length, 1);
});

test('worklet ready/stats and track state are logged', async () => {
    const h = createHarness();
    await h.pipeline.start();
    h.nodes[0].port.emit({ type: 'ready', sampleRate: 48000 });
    h.nodes[0].port.emit({ type: 'stats', processCalls: 375, emptyInputCalls: 0, chunksEmitted: 50 });
    assert.ok(hasLog(h, 'readyState=live'));
    assert.ok(hasLog(h, 'AudioWorklet ready'));
    assert.ok(hasLog(h, 'processCalls=375'));
    h.streams[0].track.listeners.mute();
    assert.ok(hasLog(h, 'muted', 'warn'));
    h.streams[0].track.listeners.unmute();
    assert.ok(hasLog(h, 'unmuted'));
});

test('first call emits PCM with no recovery when graph is healthy', async () => {
    const h = createHarness();
    await h.pipeline.start();
    h.pipeline.armWatchdog();
    h.nodes[0].port.emit(pcmChunk());
    await h.clock.fireAll();
    assert.equal(h.pcm.length, 1);
    assert.equal(h.contexts.length, 1);
    assert.equal(h.streams.length, 1);
    assert.equal(h.clock.pending, 0, 'watchdog disarms after PCM flows');
});

test('stall triggers one rebuild (reusing the stream) and then PCM flows', async () => {
    const h = createHarness();
    await h.pipeline.start();
    h.pipeline.armWatchdog();
    await h.clock.fireAll();
    assert.equal(h.contexts.length, 2);
    assert.equal(h.contexts[0].closed, true);
    assert.equal(h.streams.length, 1, 'first recovery reuses the stream');
    assert.ok(hasLog(h, 'stall', 'warn'));
    h.nodes[1].port.emit(pcmChunk());
    await h.clock.fireAll();
    assert.equal(h.pcm.length, 1);
    assert.equal(h.contexts.length, 2);
});

test('second recovery re-acquires getUserMedia', async () => {
    const h = createHarness();
    await h.pipeline.start();
    h.pipeline.armWatchdog();
    await h.clock.fireAll();
    await h.clock.fireAll();
    assert.equal(h.contexts.length, 3);
    assert.equal(h.streams.length, 2);
    assert.equal(h.streams[0].track.stopped, true);
});

test('recovery is capped and then logs an error without looping', async () => {
    const h = createHarness();
    await h.pipeline.start();
    h.pipeline.armWatchdog();
    for (let i = 0; i < 10; i++) {
        await h.clock.fireAll();
    }
    assert.equal(h.contexts.length, 1 + 3);
    assert.ok(hasLog(h, 'giving up', 'error'));
    assert.equal(h.clock.pending, 0);
});

test('watchdog is inert while muted and re-arms without recovery', async () => {
    const h = createHarness();
    await h.pipeline.start();
    h.pipeline.setMuted(true);
    h.pipeline.armWatchdog();
    await h.clock.fireAll();
    assert.equal(h.contexts.length, 1);
    assert.equal(h.clock.pending, 1, 'still watching');
    h.pipeline.setMuted(false);
    await h.clock.fireAll();
    assert.equal(h.contexts.length, 2, 'recovers once unmuted and stalled');
});

test('watchdog is inert when the transport is closed', async () => {
    const h = createHarness();
    await h.pipeline.start();
    h.transportOpen = false;
    h.pipeline.armWatchdog();
    await h.clock.fireAll();
    assert.equal(h.contexts.length, 1);
});

test('setMuted toggles the track and notifies the worklet', async () => {
    const h = createHarness();
    await h.pipeline.start();
    h.pipeline.setMuted(true);
    assert.equal(h.streams[0].track.enabled, false);
    assert.deepEqual(h.nodes[0].port.posted.at(-1), { type: 'mute', value: true });
});

test('stop clears timers and closes contexts and tracks', async () => {
    const h = createHarness();
    await h.pipeline.start();
    h.pipeline.armWatchdog();
    h.pipeline.stop();
    assert.equal(h.clock.pending, 0);
    assert.equal(h.contexts[0].closed, true);
    assert.equal(h.streams[0].track.stopped, true);
    await h.clock.fireAll();
    assert.equal(h.contexts.length, 1);
});
