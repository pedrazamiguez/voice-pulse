#!/usr/bin/env bash
set -euo pipefail

LOAD_HOST="${LOAD_HOST:-localhost}"
LOAD_PORT="${LOAD_PORT:-8080}"
LOAD_TLS="${LOAD_TLS:-false}"
STAGES="${STAGES:-1000 5000 10000}"
STAGE_DURATION_SECONDS="${STAGE_DURATION_SECONDS:-30}"
STAGE_RAMP_SECONDS="${STAGE_RAMP_SECONDS:-60}"
KAFKA_BOOTSTRAP="${KAFKA_BOOTSTRAP:-kafka-1:29092}"
KAFKA_CONTAINER="${KAFKA_CONTAINER:-voicepulse-kafka-1}"

echo "=== VoicePulse Multi-Node Staged Benchmark (1,000 -> 5,000 -> 10,000) ==="
LOAD_ENFORCE_HOST_TUNING="${LOAD_ENFORCE_HOST_TUNING:-true}" ./scripts/load-capacity-preflight.sh

echo "--- Verifying telephony.calls.raw partition count (>= 12) ---"
PARTITIONS_OUT="$(docker exec "${KAFKA_CONTAINER}" kafka-topics --bootstrap-server "${KAFKA_BOOTSTRAP}" --describe --topic telephony.calls.raw)"
echo "$PARTITIONS_OUT"
PARTITION_COUNT="$(echo "$PARTITIONS_OUT" | grep -c "Partition:" || true)"
if (( PARTITION_COUNT < 12 )); then
    echo "❌ Expected >= 12 partitions on telephony.calls.raw, found ${PARTITION_COUNT}" >&2
    exit 1
fi
echo "✅ Verified ${PARTITION_COUNT} partitions on telephony.calls.raw."

for callers in $STAGES; do
    echo ""
    echo "=== Executing stage: ${callers} concurrent callers (ramp=${STAGE_RAMP_SECONDS}s, duration=${STAGE_DURATION_SECONDS}s) ==="
    ./mvnw -pl load-generator test-compile gatling:test \
        -Dvoicepulse.load.profile=storm_surge \
        -Dvoicepulse.load.gateway.host="${LOAD_HOST}" \
        -Dvoicepulse.load.gateway.port="${LOAD_PORT}" \
        -Dvoicepulse.load.gateway.tls="${LOAD_TLS}" \
        -Dvoicepulse.load.concurrent-callers="${callers}" \
        -Dvoicepulse.load.ramp-seconds="${STAGE_RAMP_SECONDS}" \
        -Dvoicepulse.load.call-duration-seconds="${STAGE_DURATION_SECONDS}"

    echo "--- Consumer group partition balance after ${callers}-caller stage ---"
    docker exec "${KAFKA_CONTAINER}" kafka-consumer-groups \
        --bootstrap-server "${KAFKA_BOOTSTRAP}" \
        --describe --group conversation-engine-workers || true
done

echo ""
echo "✅ All multi-node staged benchmarks completed."
