#!/usr/bin/env bash
set -euo pipefail

LOAD_HOST="${LOAD_HOST:-localhost}"
LOAD_PORT="${LOAD_PORT:-8080}"
LOAD_CALLERS="${LOAD_CALLERS:-200}"
LOAD_CALL_DURATION_SECONDS="${LOAD_CALL_DURATION_SECONDS:-15}"
CONVERSATION_ACTUATOR_URL="${CONVERSATION_ACTUATOR_URL:-http://localhost:8081/actuator}"
SAMPLING_RATES="${SAMPLING_RATES:-1.0 0.10 0.05}"

echo "=== VoicePulse OTel Head-Based Sampling A/B Comparison ==="
echo "  Callers=${LOAD_CALLERS}, Duration=${LOAD_CALL_DURATION_SECONDS}s, Rates=[${SAMPLING_RATES}]"

for rate in $SAMPLING_RATES; do
    echo ""
    echo "--- Running A/B arm: OTEL_TRACING_SAMPLING_PROBABILITY=${rate} ---"
    OTEL_TRACING_SAMPLING_PROBABILITY="$rate" docker compose up -d --no-build edge-gateway-service conversation-engine routing-handoff-service

    echo "Waiting for gateway and conversation-engine health..."
    for url in "http://${LOAD_HOST}:${LOAD_PORT}/actuator/health" "${CONVERSATION_ACTUATOR_URL}/health"; do
        for _ in $(seq 1 45); do
            if curl -fsS "$url" 2>/dev/null | grep -Eq '"status"[[:space:]]*:[[:space:]]*"UP"'; then
                break
            fi
            sleep 1
        done
    done

    LOAD_HOST="$LOAD_HOST" \
    LOAD_PORT="$LOAD_PORT" \
    LOAD_PROFILE="smoke" \
    LOAD_CALLERS="$LOAD_CALLERS" \
    LOAD_CALL_DURATION_SECONDS="$LOAD_CALL_DURATION_SECONDS" \
    CONVERSATION_ACTUATOR_URL="$CONVERSATION_ACTUATOR_URL" \
        ./scripts/load-smoke-gate.sh

    echo "Container CPU & Memory snapshot (OTEL_TRACING_SAMPLING_PROBABILITY=${rate}):"
    docker stats --no-stream --format "table {{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}" \
        voicepulse-edge-gateway voicepulse-conversation-engine voicepulse-kafka voicepulse-otel-collector || true
done

echo ""
echo "✅ OTel A/B sampling comparison complete."
