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

while [[ $# -gt 0 ]]; do
    case "$1" in
        --mode)
            DEMO_MODE="${2:-}"
            shift 2
            ;;
        *)
            log_fail "Unknown argument: $1 (supported: --mode <local|hybrid|mock|cloud>)"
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
        local running exit_code
        running=$(docker inspect --format='{{.State.Running}}' "$container_name" 2>/dev/null || echo "true")
        exit_code=$(docker inspect --format='{{.State.ExitCode}}' "$container_name" 2>/dev/null || echo "1")
        if [ "$running" = "false" ] && [ "$exit_code" = "0" ]; then
            log_success "${container_name} completed with exit code 0"
            return 0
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

log_info "Verifying VoicePulse Demo Stack (DEMO_MODE=${DEMO_MODE})..."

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

echo ""
log_success "VoicePulse live demo stack verified end-to-end (DEMO_MODE=${DEMO_MODE})!"
log_info "Caller Softphone: http://localhost:8080/softphone/"
log_info "Operator Console: http://localhost:8082/console/"
