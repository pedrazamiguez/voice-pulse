#!/usr/bin/env bash
set -euo pipefail

LOAD_HOST="${LOAD_HOST:-localhost}"
LOAD_PORT="${LOAD_PORT:-8080}"
LOAD_TLS="${LOAD_TLS:-false}"
LOAD_CALLERS="${LOAD_CALLERS:-100}"
LOAD_RAMP_SECONDS="${LOAD_RAMP_SECONDS:-30}"
LOAD_CALL_DURATION_SECONDS="${LOAD_CALL_DURATION_SECONDS:-600}"
SAMPLE_INTERVAL_SECONDS="${SAMPLE_INTERVAL_SECONDS:-30}"
CONVERSATION_ACTUATOR_URL="${CONVERSATION_ACTUATOR_URL:-http://localhost:8081/actuator}"

SCHEME="http"
[[ "$LOAD_TLS" == "true" ]] && SCHEME="https"
GATEWAY_ACTUATOR_URL="${SCHEME}://${LOAD_HOST}:${LOAD_PORT}/actuator"

echo "=== VoicePulse Sustained Soak Monitor ==="
echo "  Target=${LOAD_HOST}:${LOAD_PORT}, Callers=${LOAD_CALLERS}, Ramp=${LOAD_RAMP_SECONDS}s, Duration=${LOAD_CALL_DURATION_SECONDS}s"

./scripts/load-capacity-preflight.sh

SAMPLER_PID=""
cleanup() {
    if [[ -n "$SAMPLER_PID" ]] && kill -0 "$SAMPLER_PID" 2>/dev/null; then
        kill "$SAMPLER_PID" 2>/dev/null || true
        wait "$SAMPLER_PID" 2>/dev/null || true
    fi
}
trap cleanup EXIT

(
    while true; do
        ts="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
        gw_prom="$(curl -fsS "${GATEWAY_ACTUATOR_URL}/prometheus" 2>/dev/null || true)"
        conv_prom="$(curl -fsS "${CONVERSATION_ACTUATOR_URL}/prometheus" 2>/dev/null || true)"
        python3 - "$ts" "$gw_prom" "$conv_prom" <<'PYEOF'
import sys

ts, gw, conv = sys.argv[1], sys.argv[2], sys.argv[3]

def extract_sum(text, prefix):
    total = 0.0
    found = False
    for line in text.splitlines():
        if line.startswith(prefix):
            total += float(line.split()[-1])
            found = True
    return total if found else 0.0

def extract_max(text, prefix):
    vals = [float(l.split()[-1]) for l in text.splitlines() if l.startswith(prefix)]
    return max(vals) if vals else 0.0

gw_direct = extract_sum(gw, 'jvm_buffer_total_capacity_bytes{id="direct"')
gw_heap = extract_sum(gw, 'jvm_memory_used_bytes{area="heap"')
conv_heap = extract_sum(conv, 'jvm_memory_used_bytes{area="heap"')
q_depth = extract_max(conv, 'voicepulse_worker_pool_queue_depth')
print(f"[SOAK {ts}] gw_direct={gw_direct/1048576:.1f}MiB gw_heap={gw_heap/1048576:.1f}MiB conv_heap={conv_heap/1048576:.1f}MiB worker_q_max={q_depth:.0f}", flush=True)
PYEOF
        sleep "$SAMPLE_INTERVAL_SECONDS"
    done
) &
SAMPLER_PID=$!

./mvnw -pl load-generator test-compile gatling:test \
    -Dvoicepulse.load.profile=soak \
    -Dvoicepulse.load.gateway.host="${LOAD_HOST}" \
    -Dvoicepulse.load.gateway.port="${LOAD_PORT}" \
    -Dvoicepulse.load.gateway.tls="${LOAD_TLS}" \
    -Dvoicepulse.load.concurrent-callers="${LOAD_CALLERS}" \
    -Dvoicepulse.load.ramp-seconds="${LOAD_RAMP_SECONDS}" \
    -Dvoicepulse.load.call-duration-seconds="${LOAD_CALL_DURATION_SECONDS}"

echo "✅ Sustained soak benchmark completed."
