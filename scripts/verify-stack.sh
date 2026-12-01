#!/usr/bin/env bash
set -euo pipefail

RED='\033[0;31m'
GREEN='\033[0;32m'
BLUE='\033[0;34m'
NC='\033[0m'

log_info() { echo -e "${BLUE}[INFO]${NC} $1"; }
log_success() { echo -e "${GREEN}[PASS]${NC} $1"; }
log_fail() { echo -e "${RED}[FAIL]${NC} $1"; exit 1; }

wait_for_healthy() {
    local container_name=$1
    local max_wait_sec=${2:-90}
    local elapsed=0

    log_info "Awaiting healthy status for ${container_name} (max ${max_wait_sec}s)..."
    while [ $elapsed -lt "$max_wait_sec" ]; do
        local health_status
        health_status=$(docker inspect --format='{{json .State.Health.Status}}' "$container_name" 2>/dev/null || echo '"unknown"')
        if [ "$health_status" = '"healthy"' ]; then
            log_success "${container_name} is healthy (${elapsed}s elapsed)"
            return 0
        fi
        sleep 2
        elapsed=$((elapsed + 2))
    done

    log_fail "${container_name} failed to become healthy within ${max_wait_sec}s (last status: ${health_status:-unknown})"
}

wait_for_http() {
    local name=$1
    local url=$2
    local max_wait_sec=${3:-60}
    local elapsed=0

    log_info "Waiting for ${name} at ${url}..."
    while [ $elapsed -lt "$max_wait_sec" ]; do
        if curl -fsS "$url" >/dev/null 2>&1; then
            log_success "${name} responded successfully"
            return 0
        fi
        sleep 2
        elapsed=$((elapsed + 2))
    done
    log_fail "${name} did not respond at ${url} within ${max_wait_sec}s"
}

wait_for_healthy "voicepulse-kafka" 60
wait_for_healthy "voicepulse-redis" 30
wait_for_healthy "voicepulse-postgres" 30
wait_for_healthy "voicepulse-edge-gateway" 90
wait_for_healthy "voicepulse-conversation-engine" 90
wait_for_healthy "voicepulse-routing-handoff" 90
wait_for_healthy "voicepulse-prometheus" 60
wait_for_healthy "voicepulse-grafana" 60

wait_for_http "OTel Collector health" "http://localhost:13133/" 30
wait_for_http "OTel Collector Prometheus exporter" "http://localhost:8889/metrics" 30

for svc in "edge-gateway-service:8080" "conversation-engine:8081" "routing-handoff-service:8082"; do
    name="${svc%%:*}"
    port="${svc##*:}"
    health=$(curl -fsS "http://localhost:${port}/actuator/health")
    [[ "$health" == *'"status":"UP"'* ]] || log_fail "${name} actuator health is not UP: ${health}"
    log_success "${name} /actuator/health is UP"

    prom=$(curl -fsS "http://localhost:${port}/actuator/prometheus")
    [[ "$prom" == *'jvm_buffer_total_capacity_bytes'* ]] || log_fail "${name} missing jvm_buffer_total_capacity_bytes"
    [[ "$prom" == *'voicepulse_'* ]] || log_fail "${name} missing voicepulse_* metrics"
    log_success "${name} /actuator/prometheus exposes VoicePulse and Netty direct memory metrics"
done

log_info "Verifying Prometheus targets and alert rules..."
targets_json=$(curl -fsS "http://localhost:9090/api/v1/targets")
python3 - "$targets_json" <<'PYEOF'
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
for job in required:
    assert jobs.get(job) == "up", f"Target {job} is not up: {jobs.get(job)}"
print("All required Prometheus targets are UP:", ", ".join(required))
PYEOF
log_success "Prometheus targets verified UP"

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

echo ""
log_success "Full VoicePulse containerized stack verified end-to-end!"
