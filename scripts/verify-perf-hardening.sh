#!/usr/bin/env bash
set -euo pipefail

echo "=== VoicePulse Performance Hardening Verification (#166) ==="

echo "[1/3] Running static analysis, ArchUnit, and 600-line audit (make pre-pr)..."
make pre-pr

echo "[2/3] Running unit & concurrency tests with PARANOID leak detection and VT pinning trace..."
./mvnw test -Dio.netty.leakDetection.level=PARANOID -Djdk.tracePinnedThreads=full -Dtest='!*IntegrationTest'

echo "[3/3] Checking optional live Docker stack metrics (if running)..."
if curl -fsS http://localhost:9090/-/ready >/dev/null 2>&1; then
    echo "Prometheus is reachable; querying jvm_buffer_total_capacity_bytes{id=\"direct\"}..."
    curl -fsS "http://localhost:9090/api/v1/query?query=jvm_buffer_total_capacity_bytes%7Bid%3D%22direct%22%7D" | head -c 500
    echo ""
    echo "Querying voicepulse_worker_pool_queue_depth..."
    curl -fsS "http://localhost:9090/api/v1/query?query=voicepulse_worker_pool_queue_depth" | head -c 500
    echo ""
else
    echo "Prometheus not running locally; skipping live stack soak query (run 'make docker-stack && make load-storm' for full soak)."
fi

echo "✅ Performance hardening verification completed cleanly."
