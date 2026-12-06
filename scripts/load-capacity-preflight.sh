#!/usr/bin/env bash
set -euo pipefail

LOAD_ENFORCE_HOST_TUNING="${LOAD_ENFORCE_HOST_TUNING:-false}"
MIN_SOMAXCONN=4096
MIN_NOFILE=65536
OS_NAME="$(uname -s)"

echo "=== VoicePulse Capacity Benchmark Host Pre-Flight ==="
echo "  OS: ${OS_NAME}"
echo "  Netty leak detection target: SIMPLE (PARANOID is reserved for load-smoke-ci / verify-perf)"

if [[ "${JAVA_TOOL_OPTIONS:-}" == *"leakDetection.level=PARANOID"* ]] || [[ "${GATEWAY_JAVA_TOOL_OPTIONS:-}" == *"leakDetection.level=PARANOID"* ]]; then
    echo "❌ PARANOID leak detection is enabled in JAVA_TOOL_OPTIONS. Capacity runs must use SIMPLE." >&2
    exit 1
fi

NOFILE_LIMIT="$(ulimit -n || echo 0)"
echo "  ulimit -n: ${NOFILE_LIMIT} (target >= ${MIN_NOFILE})"

SOMAXCONN_VAL=0
if [[ "$OS_NAME" == "Linux" ]]; then
    SOMAXCONN_VAL="$(sysctl -n net.core.somaxconn 2>/dev/null || echo 0)"
    echo "  net.core.somaxconn: ${SOMAXCONN_VAL} (target >= ${MIN_SOMAXCONN})"
elif [[ "$OS_NAME" == "Darwin" ]]; then
    SOMAXCONN_VAL="$(sysctl -n kern.ipc.somaxconn 2>/dev/null || echo 0)"
    echo "  kern.ipc.somaxconn: ${SOMAXCONN_VAL} (macOS workstation; Linux target >= ${MIN_SOMAXCONN})"
fi

TUNING_OK=true
if [[ "$NOFILE_LIMIT" != "unlimited" ]] && (( NOFILE_LIMIT < MIN_NOFILE )); then
    TUNING_OK=false
fi
if (( SOMAXCONN_VAL < MIN_SOMAXCONN )); then
    TUNING_OK=false
fi

if [[ "$TUNING_OK" != "true" ]]; then
    if [[ "$OS_NAME" == "Linux" && "$LOAD_ENFORCE_HOST_TUNING" == "true" ]]; then
        echo "❌ Linux host tuning below capacity thresholds (somaxconn >= ${MIN_SOMAXCONN}, ulimit -n >= ${MIN_NOFILE})." >&2
        exit 1
    fi
    echo "⚠️  Host tuning below capacity target (non-fatal unless Linux with LOAD_ENFORCE_HOST_TUNING=true)."
else
    echo "✅ Host tuning meets capacity benchmark thresholds."
fi
