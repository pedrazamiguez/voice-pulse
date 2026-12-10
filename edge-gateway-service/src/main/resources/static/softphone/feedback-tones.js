/**
 * Caller feedback tones synthesized with Web Audio so handoff state changes are audible.
 */
window.FeedbackTones = {
    /** Plays a short sequence of sine tones; resolves to the total duration in ms. */
    play(audioContext, frequencies, toneMs = 180, gapMs = 60) {
        if (!audioContext || audioContext.state === 'closed') return 0;
        const start = audioContext.currentTime + 0.02;
        frequencies.forEach((freq, i) => {
            const t0 = start + (i * (toneMs + gapMs)) / 1000;
            const osc = audioContext.createOscillator();
            const gain = audioContext.createGain();
            osc.type = 'sine';
            osc.frequency.value = freq;
            gain.gain.setValueAtTime(0.0001, t0);
            gain.gain.exponentialRampToValueAtTime(0.25, t0 + 0.02);
            gain.gain.exponentialRampToValueAtTime(0.0001, t0 + toneMs / 1000);
            osc.connect(gain);
            gain.connect(audioContext.destination);
            osc.start(t0);
            osc.stop(t0 + toneMs / 1000 + 0.02);
            osc.onended = () => {
                try { osc.disconnect(); gain.disconnect(); } catch (e) { /* ignore */ }
            };
        });
        return frequencies.length * (toneMs + gapMs);
    },
    queued(audioContext) {
        return this.play(audioContext, [440, 440], 150, 120);
    },
    completed(audioContext) {
        return this.play(audioContext, [523.25, 659.25, 783.99], 200, 60);
    }
};
