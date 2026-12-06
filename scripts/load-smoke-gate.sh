#!/usr/bin/env bash
set -euo pipefail

SELF_CONTAINED=false
while [[ $# -gt 0 ]]; do
    case "$1" in
        --self-contained)
            SELF_CONTAINED=true
            shift
            ;;
        *)
            echo "❌ Unknown argument: $1" >&2
            echo "Usage: $0 [--self-contained]" >&2
            exit 2
            ;;
    esac
done

LOAD_HOST="${LOAD_HOST:-localhost}"
LOAD_PORT="${LOAD_PORT:-8080}"
LOAD_TLS="${LOAD_TLS:-false}"
LOAD_PROFILE="${LOAD_PROFILE:-smoke}"
LOAD_FRAME_INTERVAL_MS="${LOAD_FRAME_INTERVAL_MS:-20}"
CONVERSATION_ACTUATOR_URL="${CONVERSATION_ACTUATOR_URL:-}"

if [[ "$SELF_CONTAINED" == "true" ]]; then
    LOAD_AWAIT_ECHO="${LOAD_AWAIT_ECHO:-true}"
    LOAD_CALLERS="${LOAD_CALLERS:-50}"
    LOAD_RAMP_SECONDS="${LOAD_RAMP_SECONDS:-5}"
    LOAD_CALL_DURATION_SECONDS="${LOAD_CALL_DURATION_SECONDS:-3}"
    LOAD_SLO_MIN_SUCCESS_PERCENT="${LOAD_SLO_MIN_SUCCESS_PERCENT:-99.0}"
    LOAD_SLO_MAX_FAILED="${LOAD_SLO_MAX_FAILED:-5}"
    LOAD_SLO_P95_MS="${LOAD_SLO_P95_MS:-500}"
    LOAD_SLO_P99_MS="${LOAD_SLO_P99_MS:-1000}"
    LOAD_SLO_MAX_MS="${LOAD_SLO_MAX_MS:-3000}"
else
    LOAD_AWAIT_ECHO="${LOAD_AWAIT_ECHO:-false}"
fi

SCHEME="http"
if [[ "$LOAD_TLS" == "true" ]]; then
    SCHEME="https"
fi
ACTUATOR_BASE="${SCHEME}://${LOAD_HOST}:${LOAD_PORT}/actuator"
DIRECT_MEMORY_CEILING_BYTES=429496730

GATEWAY_PID=""
GATEWAY_LOG=""

cleanup() {
    local exit_code=$?
    if [[ -n "$GATEWAY_PID" ]] && kill -0 "$GATEWAY_PID" 2>/dev/null; then
        kill "$GATEWAY_PID" 2>/dev/null || true
        wait "$GATEWAY_PID" 2>/dev/null || true
    fi
    if [[ $exit_code -ne 0 && -n "$GATEWAY_LOG" && -f "$GATEWAY_LOG" ]]; then
        echo "--- Gateway log tail (last 80 lines) ---" >&2
        tail -n 80 "$GATEWAY_LOG" >&2 || true
    fi
    if [[ -n "$GATEWAY_LOG" && -f "$GATEWAY_LOG" ]]; then
        rm -f "$GATEWAY_LOG"
    fi
}
trap cleanup EXIT

find_gateway_jar() {
    find edge-gateway-service/target -maxdepth 1 -type f \
        -name "edge-gateway-service-*-exec.jar" \
        | sort -V \
        | tail -n 1
}

if [[ "$SELF_CONTAINED" == "true" ]]; then
    echo "=== [1/4] Preparing self-contained edge-gateway-service (loopback + PARANOID) ==="
    JAR_PATH="$(find_gateway_jar || true)"
    if [[ -z "$JAR_PATH" ]]; then
        echo "Packaging edge-gateway-service..."
        ./mvnw -B -pl edge-gateway-service -am install -DskipTests -q
        ./mvnw -B -pl edge-gateway-service package spring-boot:repackage -DskipTests -q
        JAR_PATH="$(find_gateway_jar || true)"
    fi
    if [[ -z "$JAR_PATH" || ! -f "$JAR_PATH" ]]; then
        echo "❌ Unable to locate edge-gateway-service executable JAR in edge-gateway-service/target" >&2
        exit 1
    fi

    GATEWAY_LOG="$(mktemp -t voicepulse-gateway-smoke.XXXXXX.log)"
    echo "Starting $JAR_PATH on port ${LOAD_PORT} (log: $GATEWAY_LOG)..."
    java \
        -Dio.netty.leakDetection.level=PARANOID \
        -XX:MaxDirectMemorySize=512m \
        -jar "$JAR_PATH" \
        --server.port="$LOAD_PORT" \
        --voicepulse.gateway.audio-publisher=loopback \
        --spring.kafka.listener.auto-startup=false \
        --voicepulse.gateway.tracing.enabled=false \
        >"$GATEWAY_LOG" 2>&1 &
    GATEWAY_PID=$!

    echo "Waiting for ${ACTUATOR_BASE}/health..."
    READY=false
    for _ in $(seq 1 45); do
        if ! kill -0 "$GATEWAY_PID" 2>/dev/null; then
            echo "❌ edge-gateway-service exited prematurely" >&2
            exit 1
        fi
        if curl -fsS "${ACTUATOR_BASE}/health" 2>/dev/null | grep -Eq '"status"[[:space:]]*:[[:space:]]*"UP"'; then
            READY=true
            break
        fi
        sleep 1
    done
    if [[ "$READY" != "true" ]]; then
        echo "❌ Timed out waiting for ${ACTUATOR_BASE}/health" >&2
        exit 1
    fi
    echo "✅ Self-contained edge-gateway-service is UP."
fi

echo "=== [2/4] Pre-flight Actuator & Prometheus checks (${ACTUATOR_BASE}) ==="
HEALTH_JSON="$(curl -fsS "${ACTUATOR_BASE}/health")"
if ! echo "$HEALTH_JSON" | grep -Eq '"status"[[:space:]]*:[[:space:]]*"UP"'; then
    echo "❌ Gateway health check failed: $HEALTH_JSON" >&2
    exit 1
fi

PRE_PROM="$(curl -fsS "${ACTUATOR_BASE}/prometheus")"
for metric in \
    "voicepulse_active_calls" \
    "voicepulse_audio_frames_ingested_total" \
    "voicepulse_netty_used_direct_memory_bytes"; do
    if ! grep -q "^${metric}" <<<"$PRE_PROM"; then
        echo "❌ Missing required Prometheus metric: ${metric}" >&2
        exit 1
    fi
done
if ! grep -q '^jvm_buffer_total_capacity_bytes{.*id="direct"' <<<"$PRE_PROM"; then
    echo "❌ Missing required Prometheus metric: jvm_buffer_total_capacity_bytes{id=\"direct\"}" >&2
    exit 1
fi

sum_metric() {
    local prom_text="$1"
    local metric_regex="$2"
    python3 -c '
import re, sys
pattern = re.compile(sys.argv[1])
total = 0.0
matched = False
for line in sys.stdin:
    if line.startswith("#") or not line.strip():
        continue
    if pattern.search(line):
        parts = line.strip().split()
        if len(parts) >= 2:
            total += float(parts[-1])
            matched = True
if not matched:
    sys.exit(1)
print(f"{total:.6f}")
' "$metric_regex" <<<"$prom_text"
}

PRE_FRAMES="$(sum_metric "$PRE_PROM" '^voicepulse_audio_frames_ingested_total(\{|\s)')"
echo "✅ Pre-flight passed (pre voicepulse_audio_frames_ingested_total=${PRE_FRAMES})."

echo "=== [3/4] Running Gatling smoke simulation (profile=${LOAD_PROFILE}, target=${LOAD_HOST}:${LOAD_PORT}) ==="
JVM_ARGS=(
    "-Dvoicepulse.load.profile=${LOAD_PROFILE}"
    "-Dvoicepulse.load.gateway.host=${LOAD_HOST}"
    "-Dvoicepulse.load.gateway.port=${LOAD_PORT}"
    "-Dvoicepulse.load.gateway.tls=${LOAD_TLS}"
    "-Dvoicepulse.load.await-echo=${LOAD_AWAIT_ECHO}"
    "-Dvoicepulse.load.frame-interval-ms=${LOAD_FRAME_INTERVAL_MS}"
)
[[ -n "${LOAD_CALLERS:-}" ]] && JVM_ARGS+=("-Dvoicepulse.load.concurrent-callers=${LOAD_CALLERS}")
[[ -n "${LOAD_RAMP_SECONDS:-}" ]] && JVM_ARGS+=("-Dvoicepulse.load.ramp-seconds=${LOAD_RAMP_SECONDS}")
[[ -n "${LOAD_CALL_DURATION_SECONDS:-}" ]] && JVM_ARGS+=("-Dvoicepulse.load.call-duration-seconds=${LOAD_CALL_DURATION_SECONDS}")
[[ -n "${LOAD_SLO_MIN_SUCCESS_PERCENT:-}" ]] && JVM_ARGS+=("-Dvoicepulse.load.slo.min-success-rate-percent=${LOAD_SLO_MIN_SUCCESS_PERCENT}")
[[ -n "${LOAD_SLO_MAX_FAILED:-}" ]] && JVM_ARGS+=("-Dvoicepulse.load.slo.max-failed-requests=${LOAD_SLO_MAX_FAILED}")
[[ -n "${LOAD_SLO_P95_MS:-}" ]] && JVM_ARGS+=("-Dvoicepulse.load.slo.p95-response-time-ms=${LOAD_SLO_P95_MS}")
[[ -n "${LOAD_SLO_P99_MS:-}" ]] && JVM_ARGS+=("-Dvoicepulse.load.slo.p99-response-time-ms=${LOAD_SLO_P99_MS}")
[[ -n "${LOAD_SLO_MAX_MS:-}" ]] && JVM_ARGS+=("-Dvoicepulse.load.slo.max-response-time-ms=${LOAD_SLO_MAX_MS}")

./mvnw -pl load-generator test-compile gatling:test "${JVM_ARGS[@]}"

echo "=== [4/4] Post-flight Prometheus & leak assertions ==="
POST_OK=false
for attempt in $(seq 1 15); do
    POST_PROM="$(curl -fsS "${ACTUATOR_BASE}/prometheus")"
    POST_FRAMES="$(sum_metric "$POST_PROM" '^voicepulse_audio_frames_ingested_total(\{|\s)')"
    ACTIVE_CALLS="$(sum_metric "$POST_PROM" '^voicepulse_active_calls(\{|\s)')"
    DIRECT_BYTES="$(sum_metric "$POST_PROM" '^jvm_buffer_total_capacity_bytes\{.*id="direct"')"

    if python3 -c '
import sys
pre_f, post_f, active, direct, ceiling = map(float, sys.argv[1:6])
ok = (post_f - pre_f) > 0 and active == 0.0 and direct <= ceiling
sys.exit(0 if ok else 1)
' "$PRE_FRAMES" "$POST_FRAMES" "$ACTIVE_CALLS" "$DIRECT_BYTES" "$DIRECT_MEMORY_CEILING_BYTES"; then
        POST_OK=true
        echo "✅ Post-flight metrics verified on attempt ${attempt}: frames_delta=$(python3 -c "print(${POST_FRAMES} - ${PRE_FRAMES})"), active_calls=${ACTIVE_CALLS}, direct_bytes=${DIRECT_BYTES} (<= ${DIRECT_MEMORY_CEILING_BYTES})."
        break
    fi
    sleep 1
done

if [[ "$POST_OK" != "true" ]]; then
    echo "❌ Post-flight metric assertions failed after 15s (pre_frames=${PRE_FRAMES}, post_frames=${POST_FRAMES:-?}, active_calls=${ACTIVE_CALLS:-?}, direct_bytes=${DIRECT_BYTES:-?})" >&2
    exit 1
fi

if [[ "$SELF_CONTAINED" == "true" ]]; then
    LEAK_COUNT="$(grep -c "LEAK:" "$GATEWAY_LOG" || true)"
    if [[ "$LEAK_COUNT" -ne 0 ]]; then
        echo "❌ Detected ${LEAK_COUNT} Netty ByteBuf LEAK entries in gateway log!" >&2
        grep -n "LEAK:" "$GATEWAY_LOG" >&2 || true
        exit 1
    fi
    echo "✅ Netty PARANOID leak check passed (0 LEAK: entries)."
fi

print_quantiles() {
    local prom_text="$1"
    local metric_name="$2"
    local extra_filter="$3"
    python3 -c '
import re, sys
prom_text, metric, extra = sys.argv[1], sys.argv[2], sys.argv[3]
vals = {}
for line in prom_text.splitlines():
    if line.startswith("#") or not line.startswith(metric):
        continue
    if extra and extra not in line:
        continue
    m = re.search(r"quantile=\"([^\"]+)\"", line)
    if m:
        vals[m.group(1)] = float(line.split()[-1]) * 1000.0
if vals:
    p50 = vals.get("0.5", float("nan"))
    p95 = vals.get("0.95", float("nan"))
    p99 = vals.get("0.99", float("nan"))
    print(f"  {metric} ({extra or \"all\"}): p50={p50:.2f}ms p95={p95:.2f}ms p99={p99:.2f}ms")
' "$prom_text" "$metric_name" "$extra_filter"
}

echo "=== Server-Side Prometheus Latency Percentiles ==="
print_quantiles "$POST_PROM" "voicepulse_audio_publish_seconds" 'outcome="success"' || true

if [[ -n "$CONVERSATION_ACTUATOR_URL" ]]; then
    CONV_PROM="$(curl -fsS "${CONVERSATION_ACTUATOR_URL}/prometheus" || true)"
    if [[ -n "$CONV_PROM" ]]; then
        print_quantiles "$CONV_PROM" "voicepulse_audio_e2e_ingestion_seconds" 'stage="consumer_ack"' || true
        print_quantiles "$CONV_PROM" "voicepulse_audio_e2e_ingestion_seconds" 'stage="worker_processed"' || true
        MAX_Q_DEPTH="$(python3 -c '
import sys
vals = [float(l.split()[-1]) for l in sys.stdin if l.startswith("voicepulse_worker_pool_queue_depth")]
print(f"{max(vals):.0f}" if vals else "0")
' <<<"$CONV_PROM" || echo "0")"
        echo "  voicepulse_worker_pool_queue_depth (max): ${MAX_Q_DEPTH}"
    fi
fi

echo "✅ Load smoke gate passed."
