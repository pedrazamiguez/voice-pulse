#!/usr/bin/env bash
set -euo pipefail

RED='\033[0;31m'
GREEN='\033[0;32m'
BLUE='\033[0;34m'
NC='\033[0m'

log_info() { echo -e "${BLUE}[INFO]${NC} $1"; }
log_success() { echo -e "${GREEN}[PASS]${NC} $1"; }
log_fail() { echo -e "${RED}[FAIL]${NC} $1"; exit 1; }

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

log_info "Validating Docker Compose configurations..."
docker compose config --quiet || log_fail "docker-compose.yml validation failed"
docker compose -f docker-compose.infra.yml config --quiet || log_fail "docker-compose.infra.yml validation failed"
docker compose -f docker-compose.multinode.yml config --quiet || log_fail "docker-compose.multinode.yml validation failed"
docker compose -f docker-compose.demo.yml config --quiet || log_fail "docker-compose.demo.yml (default/mock/cloud) validation failed"
docker compose -f docker-compose.demo.yml --profile hybrid config --quiet || log_fail "docker-compose.demo.yml (--profile hybrid) validation failed"
docker compose -f docker-compose.demo.yml --profile local-ai config --quiet || log_fail "docker-compose.demo.yml (--profile local-ai) validation failed"
docker compose -f docker-compose.demo.yml --profile observability config --quiet || log_fail "docker-compose.demo.yml (--profile observability) validation failed"
docker compose -f docker-compose.demo.yml --profile local-ai --profile observability config --quiet || log_fail "docker-compose.demo.yml (--profile local-ai --profile observability) validation failed"
docker compose -f docker-compose.demo.yml --profile hybrid --profile observability config --quiet || log_fail "docker-compose.demo.yml (--profile hybrid --profile observability) validation failed"
log_success "Docker Compose configurations are valid"

log_info "Validating Prometheus configuration and alert rules via promtool..."
docker run --rm --entrypoint promtool \
  -v "${REPO_ROOT}/observability/prometheus:/etc/prometheus:ro" \
  prom/prometheus:v3.2.1 \
  check config /etc/prometheus/prometheus.yml || log_fail "promtool check config failed"

docker run --rm --entrypoint promtool \
  -v "${REPO_ROOT}/observability/prometheus:/etc/prometheus:ro" \
  prom/prometheus:v3.2.1 \
  check rules /etc/prometheus/alerts.yml || log_fail "promtool check rules failed"

docker run --rm --entrypoint promtool \
  -v "${REPO_ROOT}/observability/prometheus:/etc/prometheus:ro" \
  prom/prometheus:v3.2.1 \
  test rules /etc/prometheus/alerts.test.yml || log_fail "promtool test rules failed"
log_success "Prometheus config, alert rules, and unit tests passed"

log_info "Validating OpenTelemetry Collector configuration..."
docker run --rm \
  -v "${REPO_ROOT}/observability/otel-collector.yml:/etc/otelcol-contrib/config.yaml:ro" \
  otel/opentelemetry-collector-contrib:0.119.0 \
  validate --config=/etc/otelcol-contrib/config.yaml || log_fail "otelcol-contrib validate failed"
log_success "OpenTelemetry Collector configuration is valid"

log_info "Validating Grafana dashboard JSON and provisioning files..."
python3 - <<'PYEOF'
import json
from pathlib import Path

dashboard_path = Path("observability/grafana/dashboards/telephony-metrics.json")
with dashboard_path.open("r", encoding="utf-8") as f:
    dashboard = json.load(f)

assert dashboard.get("uid") == "voicepulse-telephony-metrics", "Unexpected dashboard uid"
assert len(dashboard.get("panels", [])) >= 8, "Expected at least 8 panels in telephony-metrics.json"

for p in [
    Path("observability/grafana/provisioning/datasources/prometheus.yml"),
    Path("observability/grafana/provisioning/dashboards/dashboards.yml"),
]:
    assert p.is_file() and p.stat().st_size > 0, f"Missing or empty provisioning file: {p}"
PYEOF
log_success "Grafana dashboard JSON and provisioning files are valid"

echo ""
log_success "All observability and compose lint checks passed!"
