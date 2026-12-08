#!/usr/bin/env bash
set -euo pipefail

RED='\033[0;31m'
GREEN='\033[0;32m'
BLUE='\033[0;34m'
YELLOW='\033[1;33m'
NC='\033[0m'

log_info() { echo -e "${BLUE}[INFO]${NC} $1"; }
log_success() { echo -e "${GREEN}[PASS]${NC} $1"; }
log_warn() { echo -e "${YELLOW}[WARN]${NC} $1"; }
log_fail() { echo -e "${RED}[FAIL]${NC} $1"; exit 1; }

DEMO_MODE="${DEMO_MODE:-local}"
DEMO_OBSERVABILITY="${DEMO_OBSERVABILITY:-false}"

while [[ $# -gt 0 ]]; do
    case "$1" in
        --mode)
            DEMO_MODE="${2:-}"
            shift 2
            ;;
        --observability)
            DEMO_OBSERVABILITY="true"
            shift
            ;;
        *)
            log_fail "Unknown argument: $1 (supported: --mode <local|hybrid|mock|cloud>, --observability)"
            ;;
    esac
done

case "$DEMO_MODE" in
    local|hybrid|mock|cloud)
        ;;
    *)
        log_fail "Unsupported DEMO_MODE='${DEMO_MODE}'. Expected one of: local, hybrid, mock, cloud"
        ;;
esac

case "$DEMO_OBSERVABILITY" in
    true|false)
        ;;
    *)
        log_fail "Unsupported DEMO_OBSERVABILITY='${DEMO_OBSERVABILITY}'. Expected one of: true, false"
        ;;
esac

wait_for_healthy() {
    local container_name=$1
    local max_wait_sec=${2:-90}
    local elapsed=0
    local health_status='"unknown"'

    log_info "Awaiting healthy status for ${container_name} (max ${max_wait_sec}s)..."
    while [ "$elapsed" -lt "$max_wait_sec" ]; do
        health_status=$(docker inspect --format='{{json .State.Health.Status}}' "$container_name" 2>/dev/null || echo '"unknown"')
        if [ "$health_status" = '"healthy"' ]; then
            log_success "${container_name} is healthy (${elapsed}s elapsed)"
            return 0
        fi
        sleep 2
        elapsed=$((elapsed + 2))
    done

    log_fail "${container_name} failed to become healthy within ${max_wait_sec}s (last status: ${health_status})"
}

wait_for_init_success() {
    local container_name=$1
    local max_wait_sec=${2:-60}
    local elapsed=0

    log_info "Awaiting completion of ${container_name} (max ${max_wait_sec}s)..."
    while [ "$elapsed" -lt "$max_wait_sec" ]; do
        local status exit_code
        status=$(docker inspect --format='{{.State.Status}}' "$container_name" 2>/dev/null || echo "missing")
        exit_code=$(docker inspect --format='{{.State.ExitCode}}' "$container_name" 2>/dev/null || echo "1")
        if [ "$status" = "exited" ]; then
            if [ "$exit_code" = "0" ]; then
                log_success "${container_name} completed with exit code 0"
                return 0
            fi
            log_fail "${container_name} exited with non-zero code ${exit_code}"
        elif [ "$status" = "dead" ]; then
            log_fail "${container_name} entered dead state (exit code ${exit_code})"
        fi
        sleep 2
        elapsed=$((elapsed + 2))
    done

    log_fail "${container_name} did not exit cleanly within ${max_wait_sec}s"
}

wait_for_http() {
    local name=$1
    local url=$2
    local max_wait_sec=${3:-60}
    local elapsed=0

    log_info "Checking ${name} at ${url}..."
    while [ "$elapsed" -lt "$max_wait_sec" ]; do
        if curl -fsS "$url" >/dev/null 2>&1; then
            log_success "${name} responded successfully"
            return 0
        fi
        sleep 2
        elapsed=$((elapsed + 2))
    done

    log_fail "${name} did not respond at ${url} within ${max_wait_sec}s"
}

log_info "Verifying VoicePulse Demo Stack (DEMO_MODE=${DEMO_MODE}, DEMO_OBSERVABILITY=${DEMO_OBSERVABILITY})..."

# 1. Core Infrastructure
wait_for_healthy "voicepulse-kafka" 60
wait_for_init_success "voicepulse-kafka-init" 45
wait_for_healthy "voicepulse-redis" 30
wait_for_healthy "voicepulse-postgres" 30

# Verify telephony.calls.outbound topic exists (retry briefly for metadata propagation)
topic_ready=false
for _ in $(seq 1 15); do
    if docker exec voicepulse-kafka kafka-topics --bootstrap-server localhost:9092 --list 2>/dev/null | tr -d '\r' | grep -qx "telephony.calls.outbound"; then
        topic_ready=true
        break
    fi
    sleep 2
done
if [ "$topic_ready" != "true" ]; then
    log_fail "Required Kafka topic 'telephony.calls.outbound' is missing"
fi
log_success "Kafka topic 'telephony.calls.outbound' provisioned"

# 2. MCP Tool Servers
wait_for_healthy "voicepulse-mcp-crm" 30
wait_for_healthy "voicepulse-mcp-ticket" 30
wait_for_healthy "voicepulse-mcp-routing" 30

wait_for_http "MCP CRM Server (/health)" "http://localhost:8091/health" 20
wait_for_http "MCP Ticket Server (/health)" "http://localhost:8092/health" 20
wait_for_http "MCP Telephony Routing Server (/health)" "http://localhost:8093/health" 20

# 3. Profiled AI Sidecars (when active)
if [ "$DEMO_MODE" = "local" ] || [ "$DEMO_MODE" = "hybrid" ]; then
    wait_for_healthy "voicepulse-stt-whisper" 180
    wait_for_http "STT Whisper Sidecar (/health)" "http://localhost:8000/health" 30
    wait_for_init_success "voicepulse-stt-whisper-init" 300

    stt_model="${STT_MODEL:-Systran/faster-whisper-small}"
    stt_models_json=$(curl -fsS "http://localhost:8000/v1/models")
    if ! python3 - "$stt_models_json" "$stt_model" <<'PYEOF'
import json, sys
payload = json.loads(sys.argv[1])
expected = sys.argv[2]
ids = [m.get("id") for m in payload.get("data", []) if isinstance(m, dict)]
if expected not in ids:
    print(f"Expected STT model '{expected}' not found in /v1/models: {ids}", file=sys.stderr)
    sys.exit(1)
print(f"STT Whisper model '{expected}' is registered in /v1/models")
PYEOF
    then
        log_fail "STT Whisper model '${stt_model}' is missing from http://localhost:8000/v1/models"
    fi
    log_success "STT Whisper model '${stt_model}' verified in /v1/models"

    wait_for_healthy "voicepulse-tts-kokoro" 180
    wait_for_http "TTS Kokoro Sidecar (/health)" "http://localhost:8880/health" 30
fi

if [ "$DEMO_MODE" = "local" ]; then
    wait_for_healthy "voicepulse-ollama" 120
    wait_for_http "Ollama LLM API (/api/tags)" "http://localhost:11434/api/tags" 30
    wait_for_init_success "voicepulse-ollama-init" 600
fi

# 4. Spring Boot Microservices
wait_for_healthy "voicepulse-edge-gateway" 120
wait_for_healthy "voicepulse-conversation-engine" 120
wait_for_healthy "voicepulse-routing-handoff" 120

for svc in "edge-gateway-service:8080" "conversation-engine:8081" "routing-handoff-service:8082"; do
    name="${svc%%:*}"
    port="${svc##*:}"
    health=$(curl -fsS "http://localhost:${port}/actuator/health")
    [[ "$health" == *'"status":"UP"'* ]] || log_fail "${name} actuator health is not UP: ${health}"
    log_success "${name} /actuator/health is UP"
done

# 5. Browser UI & Console Bridge Configuration
wait_for_http "Caller Softphone UI" "http://localhost:8080/softphone/index.html" 20
wait_for_http "Operator Console UI" "http://localhost:8082/console/index.html" 20

console_config=$(curl -fsS "http://localhost:8082/api/operators/console/config")
expected_ws="${GATEWAY_WS_BASE_URL:-ws://localhost:8080}"
if [[ "$console_config" != *"$expected_ws"* ]]; then
    log_fail "Operator Console gatewayWsBaseUrl does not contain '${expected_ws}': ${console_config}"
fi
log_success "Operator Console bridge URL verified (${expected_ws})"

# 6. Optional Observability Profile (when DEMO_OBSERVABILITY=true)
if [ "$DEMO_OBSERVABILITY" = "true" ]; then
    log_info "Verifying optional observability stack (OTel Collector, Prometheus, Grafana)..."
    wait_for_healthy "voicepulse-prometheus" 60
    wait_for_healthy "voicepulse-grafana" 60
    wait_for_http "OTel Collector health" "http://localhost:13133/" 30
    wait_for_http "OTel Collector Prometheus exporter" "http://localhost:8889/metrics" 30

    for svc in "edge-gateway-service:8080" "conversation-engine:8081" "routing-handoff-service:8082"; do
        name="${svc%%:*}"
        port="${svc##*:}"
        prom=$(curl -fsS "http://localhost:${port}/actuator/prometheus")
        [[ "$prom" == *'jvm_buffer_total_capacity_bytes'* ]] || log_fail "${name} missing jvm_buffer_total_capacity_bytes"
        [[ "$prom" == *'voicepulse_'* ]] || log_fail "${name} missing voicepulse_* metrics"
        log_success "${name} /actuator/prometheus exposes VoicePulse and Netty direct memory metrics"
    done

    log_info "Verifying Prometheus active targets (retrying up to 30s for initial scrape)..."
    targets_ready=false
    for _ in $(seq 1 15); do
        targets_json=$(curl -fsS "http://localhost:9090/api/v1/targets")
        if python3 - "$targets_json" <<'PYEOF'
import json, sys
data = json.loads(sys.argv[1])
active = data["data"]["activeTargets"]
jobs = {t["labels"]["job"]: t["health"] for t in active}
required = [
    "edge-gateway-service",
    "conversation-engine",
    "routing-handoff-service",
    "otel-collector",
    "prometheus",
]
missing_or_down = [j for j in required if jobs.get(j) != "up"]
if missing_or_down:
    sys.exit(1)
print("All required Prometheus targets are UP:", ", ".join(required))
PYEOF
        then
            targets_ready=true
            break
        fi
        sleep 2
    done
    if [ "$targets_ready" != "true" ]; then
        log_fail "Required Prometheus targets did not all report UP within 30s"
    fi
    log_success "Prometheus targets verified UP"

    log_info "Verifying Prometheus alert rules..."
    rules_json=$(curl -fsS "http://localhost:9090/api/v1/rules")
    python3 - "$rules_json" <<'PYEOF'
import json, sys
data = json.loads(sys.argv[1])
alerts = {
    rule["name"]
    for group in data["data"]["groups"]
    for rule in group["rules"]
    if rule.get("type") == "alerting"
}
expected = {"HighConsumerLag", "NettyDirectMemoryLeak", "TTFADegradation", "ExcessiveAudioDrops"}
missing = expected - alerts
assert not missing, f"Missing Prometheus alert rules: {missing}"
print("Loaded Prometheus alert rules:", ", ".join(sorted(alerts)))
PYEOF
    log_success "Prometheus SLO alert rules verified"

    log_info "Verifying Grafana datasource and dashboard provisioning..."
    gf_auth="admin:${GF_ADMIN_PASSWORD:-voicepulse}"
    curl -fsS -u "$gf_auth" "http://localhost:3000/api/datasources/uid/prometheus" | grep -q '"uid":"prometheus"' || \
        log_fail "Grafana Prometheus datasource not provisioned"
    curl -fsS -u "$gf_auth" "http://localhost:3000/api/dashboards/uid/voicepulse-telephony-metrics" | grep -q '"uid":"voicepulse-telephony-metrics"' || \
        log_fail "Grafana telephony-metrics dashboard not provisioned"
    log_success "Grafana datasource and telephony-metrics dashboard provisioned"
fi

echo ""
log_success "VoicePulse live demo stack verified end-to-end (DEMO_MODE=${DEMO_MODE}, DEMO_OBSERVABILITY=${DEMO_OBSERVABILITY})!"
log_info "Caller Softphone: http://localhost:8080/softphone/"
log_info "Operator Console: http://localhost:8082/console/"
if [ "$DEMO_OBSERVABILITY" = "true" ]; then
    log_info "Grafana:          http://localhost:3000"
    log_info "Prometheus:       http://localhost:9090"
fi
