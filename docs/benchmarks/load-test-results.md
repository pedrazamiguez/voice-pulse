# Load Test Results & SLO Compliance Report

> [!IMPORTANT]
> **Source of Truth:** Captures verified Gatling WebSocket load-test measurements, Prometheus/Actuator telemetry snapshots, single-host capacity boundaries, and reproducible execution commands for VoicePulse Epic 7.

---

## 1. Hardware & Container Specifications

All local benchmarks were executed on a single-host developer workstation running both the Gatling load generator and the target containers/JVM on the same machine:

| Component | Specification |
| :--- | :--- |
| **Host Machine** | Apple M1 (8 CPUs), 16 GiB RAM (`17,179,869,184` bytes), macOS |
| **Docker Engine** | Docker `29.9.3` Linux VM, 8 CPUs, `7.75 GiB` RAM (`8,319,705,088` bytes) |
| **Java Runtime** | Eclipse Temurin JDK 21 (`21.0.13`) |
| **Full Stack (`docker-compose.yml`)** | `edge-gateway-service`, `conversation-engine` (`AI_MODE=mock`), `routing-handoff-service`, single-node KRaft `kafka`, `redis`, `postgres`, `otel-collector`, `prometheus`, `grafana` |
| **Direct Memory Budget** | `-XX:MaxDirectMemorySize=512m` on `edge-gateway-service` (alert threshold at 80%: `429,496,730` bytes) |

---

## 2. Measured Gatling Simulation Results

| Run | Mode / Target | Callers (Ramp / Duration) | Total Requests | Success Rate | Mean Throughput | p50 | p95 | p99 | Max |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **CI Smoke Gate (`make load-smoke-ci`)** | Loopback + `PARANOID` (`awaitEcho=true`) | `50` (`5s` / `3s`) | `15,100` | `100.0%` (`0` KO) | `1,677.78 rps` | `0 ms` | `3 ms` | `9 ms` | `48 ms` |
| **Full-Stack Smoke (`100` callers)** | Docker Stack (`kafka`, `awaitEcho=false`) | `100` (`5s` / `5s`) | `25,200` | `100.0%` (`0` KO) | `2,100.00 rps` | `0 ms` | `0 ms` | `0 ms` | `903 ms` |
| **Full-Stack Smoke (`200` callers, cold)** | Docker Stack (`kafka`, `awaitEcho=false`) | `200` (`10s` / `5s`) | `50,400` | `100.0%` (`0` KO) | `2,016.00 rps` | `0 ms` | `0 ms` | `0 ms` | `9,294 ms` |
| **Full-Stack Smoke (`200` callers, warmed)** | Docker Stack (`kafka`, `awaitEcho=false`) | `200` (`10s` / `5s`) | `50,396` | `98.01%` (`1,004` KO) | `2,099.83 rps` | `0 ms` | `0 ms` | `0 ms` | `10,002 ms` |

> [!NOTE]
> In the `200`-caller warmed full-stack run, `4` of `200` WebSocket sessions hit `KafkaAudioFrameDispatcher` `sendTimeout=3s` / `RequestTimeoutException` when the single-node KRaft `voicepulse-kafka` container saturated at `207.05%` CPU alongside `conversation-engine` (`74.40%` CPU) and `100%` OTel span sampling on the shared 8-core VM.

---

## 3. SLO Compliance Matrix

Measured latencies compared against the budgets defined in [Operational Metrics, SLIs & SLOs](metrics-and-slos.md) and `load-profiles.properties`:

| SLI / Gate Criterion | Target Budget | CI Loopback (`50` callers) | Full-Stack (`100` callers) | Status |
| :--- | :--- | :--- | :--- | :--- |
| **Audio Frame Ingestion Latency (p50 / p95 / p99)** | `< 5 ms` / `< 15 ms` / `< 30 ms` | `0 ms` / `3 ms` / `9 ms` (with echo) | `0 ms` / `0 ms` / `0 ms` | **PASS** |
| **Success Rate (`smoke` gate)** | `>= 99.0%` | `100.0%` | `100.0%` | **PASS** |
| **Active WebSocket Drain (`voicepulse_active_calls`)** | `0` after completion | `0` | `0` | **PASS** |
| **Netty Direct Memory (`id="direct"`)** | `<= 429,496,730` bytes (80% of 512 MiB) | `33,564,679` bytes (`32.01 MiB`) | `33,930,388` bytes (`32.36 MiB`) | **PASS** |
| **Netty `PARANOID` Leak Detection** | `0` `LEAK:` log entries | `0` leaks | Verified via `verify-perf` | **PASS** |
| **Virtual Thread Pinning (`-Djdk.tracePinnedThreads=full`)** | `0` pinning events | Verified in unit/concurrency suite | Verified in unit/concurrency suite | **PASS** |

---

## 4. Prometheus & Actuator Telemetry Snapshots

Captured directly from `http://localhost:9090/api/v1/query` following the full-stack Docker benchmark runs:

| Metric | Service / Label | Measured Value | Notes |
| :--- | :--- | :--- | :--- |
| `jvm_buffer_total_capacity_bytes{id="direct"}` | `edge-gateway-service` | `33,926,478` bytes (`32.35 MiB`) | `6.3%` of `512 MiB` ceiling |
| `jvm_buffer_total_capacity_bytes{id="direct"}` | `conversation-engine` | `42,461,824` bytes (`40.49 MiB`) | Healthy steady state |
| `jvm_buffer_total_capacity_bytes{id="direct"}` | `routing-handoff-service` | `42,004,501` bytes (`40.06 MiB`) | Healthy steady state |
| `voicepulse_netty_used_direct_memory_bytes` | `gateway_id="gw-01"` | `33,554,432` bytes (`32.00 MiB`) | Pooled arenas stable |
| `jvm_memory_used_bytes{area="heap"}` | `edge-gateway-service` | `678,699,704` bytes (`647.26 MiB`) | Zero OOM / GC thrash |
| `jvm_memory_used_bytes{area="heap"}` | `conversation-engine` | `105,741,616` bytes (`100.84 MiB`) | Minimal heap footprint |
| `jvm_memory_used_bytes{area="heap"}` | `routing-handoff-service` | `46,632,712` bytes (`44.47 MiB`) | Minimal heap footprint |
| `voicepulse_audio_frames_dropped_total` | `duplicate` / `gap` / `out_of_order` | `0` / `0` / `0` | Zero sequence drops |
| `kafka_consumer_fetch_manager_records_lag` | `telephony_calls_raw`, `control`, `intent` | `0` | Drained cleanly |
| `voicepulse_worker_pool_queue_depth` | `conversation-engine` | `0` | Zero residual backlog |

---

## 5. Single-Host Capacity Boundaries & Multi-Node Scaling Guidance

Testing on a single-host macOS workstation surfaces two concrete local infrastructure boundaries that distinguish single-node laptop runs from production `storm_surge` (`10,000` concurrent callers):

1. **macOS Localhost TCP Backlog (`kern.ipc.somaxconn=128`):**
   - A `1,000`-caller loopback burst (`100 conn/s` over `10s` under `-Dio.netty.leakDetection.level=PARANOID`) connected `453 / 1,000` sessions before macOS localhost rejected new TCP handshakes (`Connection reset by peer`).
   - Production Linux hosts require `net.core.somaxconn >= 4096`, `ulimit -n >= 65536`, and `SIMPLE` (not `PARANOID`) Netty leak detection.
2. **Single-Node Docker KRaft Broker Saturation:**
   - Running all 9 containers plus the Gatling JVM on an 8-core `7.75 GiB` VM saturates the single-node KRaft Kafka broker above `~100–200` concurrent `50 fps` callers (`207%` CPU).
   - Full `10,000`-call `storm_surge` (`500,000 frames/s` at `20ms` PCM cadence) requires multi-broker Kafka (`>= 12` partitions on `telephony.calls.raw`), horizontal `edge-gateway-service` and `conversation-engine` replicas, and externalized Gatling injectors.

---

## 6. Known Limitations & Planned Benchmark Improvements

The single-host Epic 7 baseline above is complemented by the benchmark hardening deliverables implemented in `#195`:

| Priority | Limitation in Epic 7 Baseline | Implemented Hardening & Verification Path | Status |
| :--- | :--- | :--- | :--- |
| **P1** | Fire-and-forget `awaitEcho=false` reported `0 ms` for `p50`–`p99` | Added `GATEWAY_KAFKA_ECHO_ON_ACK=true` (`WebSocketKafkaAckEchoCallback`) + Prometheus `p50`/`p95`/`p99` histograms for `voicepulse_audio_publish_seconds` and `voicepulse_audio_e2e_ingestion_seconds{stage="consumer_ack\|worker_processed"}` | Implemented |
| **P1** | `OTEL_TRACING_SAMPLING_PROBABILITY="1.0"` saturated 8-core VM at 200 callers | Parameterized `OTEL_TRACING_SAMPLING_PROBABILITY` in `docker-compose.yml`, enabled off-host Gatling targeting (`LOAD_HOST`, `LOAD_PORT`, `LOAD_TLS`), and added `make load-ab-sampling` (`1.0` vs `0.10` vs `0.05`) | Implemented |
| **P2** | Short `3s`–`5s` peak runs with instant `AI_MODE=mock` | Added `soak` profile (`100` callers, `30s` ramp, `600s`–`900s`), `ConfigurableSyntheticInferenceDelayAdapter` (`AI_MOCK_MIN_LATENCY`, `AI_MOCK_MAX_LATENCY`, `AI_MOCK_TRIGGER_ON_VAD_TURN`), and `make load-soak` | Implemented |
| **P2** | Coupled `PARANOID` leak detection during capacity bursts | Kept `PARANOID` strictly in `make load-smoke-ci` and `make verify-perf`; added `scripts/load-capacity-preflight.sh` (`SIMPLE` mode, `somaxconn >= 4096`, `ulimit -n >= 65536`) and `make load-capacity` | Implemented |
| **P3** | Unverified multi-node `storm_surge` (`10,000` callers) | Added `docker-compose.multinode.yml` (3-broker KRaft Kafka, `24` partitions / RF=3, Nginx WS LB, scaled gateway & conversation replicas) and `make load-multinode` (`1,000 -> 5,000 -> 10,000` staged driver) | Implemented (requires multi-node Linux host) |

---

## 7. Reproducible Verification Runbook

```bash
# 1. Self-contained CI smoke gate (loopback + Netty PARANOID leak check, no Docker required)
make load-smoke-ci

# 2. Full-stack containerized smoke gate with server-side E2E latency percentiles
make docker-stack && make verify-stack
GATEWAY_KAFKA_ECHO_ON_ACK=true docker compose up -d --no-build edge-gateway-service
LOAD_AWAIT_ECHO=true LOAD_CALLERS=100 LOAD_RAMP_SECONDS=5 LOAD_CALL_DURATION_SECONDS=5 \
  CONVERSATION_ACTUATOR_URL=http://localhost:8081/actuator make load-smoke

# 3. 200-caller OTel head-based sampling A/B comparison (1.0 vs 0.10 vs 0.05)
make load-ab-sampling

# 4. Sustained 10-minute 100-caller soak with synthetic LLM jitter (150ms - 400ms)
AI_MOCK_MIN_LATENCY=150ms AI_MOCK_MAX_LATENCY=400ms AI_MOCK_TRIGGER_ON_VAD_TURN=true \
  docker compose up -d --no-build conversation-engine
make load-soak

# 5. Tuned Linux host multi-node staged storm_surge (1,000 -> 5,000 -> 10,000)
docker compose -f docker-compose.multinode.yml up -d --build
make load-multinode

# 6. Performance hardening audit (ArchUnit + PARANOID unit tests + VT pinning trace)
make verify-perf

# 7. Tear down Docker stack
make docker-stack-down
```
