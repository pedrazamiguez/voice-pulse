# Live Voice Demo Guide (`make demo`)

> [!IMPORTANT]
> **Presenter & Developer Runbook:** Step-by-step guide to launching and demonstrating the complete **SkyWay Airlines International Disruption Hotline** end-to-end live voice pipeline — from browser microphone capture through local STT/LLM/TTS + MCP tool calling to live human operator voice handoff.

---

## 1. Architecture & Port Map

```
Caller Softphone (:8080/softphone/)
   │  16 kHz Mono Linear PCM + JSON Captions (WebSocket)
   ▼
edge-gateway-service (:8080) ◄──────────────────────────────────────┐
   │  telephony.calls.raw / control / outbound (Kafka :9092)        │ Bidirectional
   ▼                                                                │ Operator Bridge
conversation-engine (:8081)                                         │ (/ws/operators/{opId}/calls/{callId}/audio)
   ├──► STT: Speaches / faster-whisper (:8000 /v1/audio/transcriptions)
   ├──► LLM: Ollama llama3.1           (:11434 /v1/chat/completions)
   ├──► TTS: Kokoro-FastAPI CPU        (:8880 /v1/audio/speech)     │
   └──► MCP HTTP Servers               (:8091 CRM, :8092 Ticket, :8093 Routing)
   │  telephony.tickets.intent (+ spoken transcript)                │
   ▼                                                                │
routing-handoff-service (:8082) ──► Redis (:6379) & PostgreSQL (:5432)
   │  ASSIGNMENT + transcript + bridgeUrl (WebSocket)
   ▼
Operator Web Console (:8082/console/) ──────────────────────────────┘
```

| Service | Host Port | Protocol / Endpoint | Responsibility |
| :--- | :---: | :--- | :--- |
| **Edge Gateway & Softphone** | `8080` | `http://localhost:8080/softphone/` | Browser softphone UI, WebSocket PCM ingestion, outbound bot TTS & operator bridge |
| **Conversation Engine** | `8081` | `http://localhost:8081/actuator/health` | VAD turn detection, barge-in preemption, STT/LLM/TTS orchestration, MCP dispatch |
| **Routing & Operator Console** | `8082` | `http://localhost:8082/console/` | Operator presence, skill-based queueing, Postgres persistence, Web Console UI |
| **MCP CRM Server** | `8091` | `POST /tools/lookup_customer` | Passenger itinerary & frequent-flyer tier lookup (`scripts/mcp/mcp_crm_server.py`) |
| **MCP Ticket Server** | `8092` | `POST /tools/finalize_ticket` | Disruption ticket draft & finalization (`scripts/mcp/mcp_ticket_server.py`) |
| **MCP Telephony Routing** | `8093` | `POST /tools/transfer_to_human_operator` | Skill queue metrics & transfer dispatch (`scripts/mcp/mcp_telephony_routing_server.py`) |
| **Speaches / faster-whisper** | `8000` | `POST /v1/audio/transcriptions` | OpenAI-compatible CPU Speech-to-Text (`local`, `hybrid` modes) |
| **Kokoro-FastAPI CPU** | `8880` | `POST /v1/audio/speech` | OpenAI-compatible CPU Text-to-Speech (`local`, `hybrid` modes) |
| **Ollama LLM** | `11434` | `POST /v1/chat/completions` | Local Llama 3.1 tool-calling inference (`local` mode) |
| **Kafka KRaft / Redis / Postgres** | `9092` / `6379` / `5432` | TCP | Event streaming backbone, presence/queue state, durable handoff storage |
| **Grafana** *(optional `observability`)* | `3000` | `http://localhost:3000` | Live VoicePulse telephony metrics & SLO dashboards (`DEMO_OBSERVABILITY=true`) |
| **Prometheus** *(optional `observability`)* | `9090` | `http://localhost:9090` | Actuator & OTel metrics scraping + SLO alert rules (`DEMO_OBSERVABILITY=true`) |
| **OTel Collector** *(optional `observability`)* | `4317` / `4318` / `8889` / `13133` | gRPC / HTTP / Prometheus / Health | OTLP trace ingestion (`4317`/`4318`), Kafka metrics exporter (`8889`), health (`13133`) |

---

## 2. `DEMO_MODE` Comparison Matrix

Choose the compute footprint that matches your machine:

| `DEMO_MODE` | Compose Profile | STT (`STT_MODE`) | TTS (`TTS_MODE`) | LLM (`AI_MODE`) | MCP Servers | Best For |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`local`** *(default)* | `local-ai` | `live` (Speaches `:8000`) | `live` (Kokoro `:8880`) | `live` (Ollama `llama3.1` `:11434`) | Live HTTP (`:8091–8093`) | Full offline local AI voice demo |
| **`hybrid`** | `hybrid` | `live` (Speaches `:8000`) | `live` (Kokoro `:8880`) | `mock` (`MockLlmConversationProcessor`) | Live HTTP (`:8091–8093`) | CPU-only laptops (skips 4.7 GB Ollama download while keeping real voice in/out) |
| **`mock`** | *(none)* | `mock` | `mock` | `mock` | Live HTTP (`:8091–8093`) | Fast smoke verification in low-RAM/CI environments |
| **`cloud`** | *(none)* | `live` (`.env.local`) | `live` (`.env.local`) | `live` (`.env.local`) | Live HTTP (`:8091–8093`) | External OpenAI-compatible APIs (configured via `.env.local`) |

### Quick Commands

```bash
# Default full local AI stack (Speaches + Kokoro + Ollama + MCP + 3 Spring services)
make demo

# CPU-friendly hybrid mode (real voice STT/TTS + deterministic Mock LLM + live MCP)
make demo DEMO_MODE=hybrid

# Low-footprint smoke mode (zero AI sidecars)
make demo DEMO_MODE=mock

# External cloud OpenAI-compatible mode (populate AI/STT/TTS_* in .env.local first)
make demo DEMO_MODE=cloud

# Optional: Enable live Grafana, Prometheus, and OTel W3C tracing alongside any mode
make demo DEMO_OBSERVABILITY=true                     # local AI + observability
make demo DEMO_MODE=hybrid DEMO_OBSERVABILITY=true   # hybrid voice + observability
make demo DEMO_MODE=mock DEMO_OBSERVABILITY=true     # mock smoke + observability
make demo DEMO_MODE=cloud DEMO_OBSERVABILITY=true    # cloud AI + observability

# Verify all containers, MCP /health, Actuator /actuator/health, active AI sidecars,
# and (when DEMO_OBSERVABILITY=true) Prometheus targets/alerts & Grafana provisioning
make verify-demo DEMO_MODE=local   # add DEMO_OBSERVABILITY=true if started with observability

# Tear down all demo services (including profiled AI and observability sidecars)
make demo-down
```

### Live Observability (`DEMO_OBSERVABILITY=true`)

Pass `DEMO_OBSERVABILITY=true` to attach the `observability` Docker Compose profile (`otel-collector`, `prometheus`, `grafana`) and automatically switch `OTEL_TRACING_EXPORT_ENABLED=true` on `edge-gateway-service`, `conversation-engine`, and `routing-handoff-service`:

* **Grafana Dashboards:** Open **http://localhost:3000** and sign in with username `admin` and password `voicepulse` (override via `GF_ADMIN_PASSWORD`). The pre-provisioned **`VoicePulse Telephony Metrics`** dashboard (`uid: voicepulse-telephony-metrics`) displays active calls, TTFA latency, Netty direct memory utilization, Kafka consumer lag, and audio drop rates.
* **Prometheus Targets & Alerts:** Open **http://localhost:9090/targets** and **http://localhost:9090/alerts** to inspect live scrapes across all three microservices and `otel-collector`, plus SLO alert rules (`HighConsumerLag`, `NettyDirectMemoryLeak`, `TTFADegradation`, `ExcessiveAudioDrops`).
* **W3C Distributed Tracing Tuning:** Traces export via OTLP/HTTP to `http://otel-collector:4318/v1/traces` at `1.0` sampling probability by default (`OTEL_TRACING_SAMPLING_PROBABILITY=1.0`). Override `OTEL_EXPORTER_OTLP_ENDPOINT`, `OTEL_TRACING_EXPORT_ENABLED`, or `OTEL_TRACING_SAMPLING_PROBABILITY` via environment variables or `.env.local` if needed.

---

## 3. Sample Passenger Fixtures (`mcp_crm_server.py`)

Use any of the preloaded SkyWay Airlines disruption fixtures during the live call:

| PNR | NATO Phonetic Prompt | Passenger | Tier | Flight | Disruption Reason | Target Skill Queue |
| :---: | :--- | :--- | :--- | :--- | :--- | :--- |
| **`A8F9X2`** *(primary)* | `Alpha 8 Foxtrot 9 Xray 2` | Andres | Gold | `SW-104` | `CANCELED_WEATHER` | `DISRUPTION_DESK_GOLD` *(or `ACCESSIBILITY` if requested)* |
| **`B7G8Y3`** | `Bravo 7 Golf 8 Yankee 3` | Elena | Platinum | `SW-208` | `DELAYED_MAINTENANCE` | `DISRUPTION_DESK_PRIORITY` |
| **`C3K9M1`** | `Charlie 3 Kilo 9 Mike 1` | Carlos | Silver | `SW-412` | `CANCELED_CREW_REST` | `DISRUPTION_DESK_STANDARD` |
| **`D4P2R8`** | `Delta 4 Papa 2 Romeo 8` | Sofia | Standard | `SW-519` | `DIVERTED_TECHNICAL` | `DISRUPTION_DESK_STANDARD` |

---

## 4. Step-by-Step Live Presenter Walkthrough

### Step 1: Boot & Verify the Stack

1. Start the demo stack:
   ```bash
   make demo DEMO_MODE=hybrid   # or `make demo` for full Ollama local-ai
   ```
   *(First boot in `local` or `hybrid` mode automatically downloads `${STT_MODEL:-Systran/faster-whisper-small}` in `voicepulse-stt-whisper-init` and caches it in the `voicepulse_stt_hf_cache` volume. In `DEMO_MODE=local`, `voicepulse-ollama-init` also pulls `llama3.1` and caches it in `voicepulse_ollama_data`.)*
2. Run the automated readiness verification:
   ```bash
   make verify-demo DEMO_MODE=hybrid
   ```
   Confirm all checks report `[PASS]` and the Console bridge URL resolves to `ws://localhost:8080`.

### Step 2: Connect the Human Operator Console

1. Open **http://localhost:8082/console/** in a browser tab.
2. Enter:
   - **Operator ID:** `op-demo-01`
   - **Display Name:** `Elena Vance`
   - **Skill Groups:** Keep all 4 checked (must include `DISRUPTION_DESK_GOLD`).
3. Click **Connect Console**.
4. Verify the presence badge switches to **`AVAILABLE`** and the signaling WebSocket badge shows **`CONNECTED`** with active **`PONG`** heartbeats.

### Step 3: Place the Caller Softphone Call

1. Open **http://localhost:8080/softphone/** in a second browser tab *(use headphones if testing on the same machine to prevent mic echo)*.
2. Click **Start Call** and grant browser microphone permission.
3. Observe:
   - Connection badge switches to **`STREAMING`** and call state badge shows **`CONNECTED`** -> **`GREETING`**.
   - Within a second, you hear the spoken AI greeting and see the **`BOT`** caption appear in **Live Captions**:
     > *"Welcome to the Airline Disruption Hotline. To quickly assist you, please state your six-character booking reference or PNR."*

### Step 4: Spoken PNR & NATO Phonetic Confirmation

1. Speak clearly into the microphone:
   > *"My booking reference is Alpha 8 Foxtrot 9 Xray 2."*
2. Pause ~0.5 seconds so the trailing-silence VAD boundary triggers STT transcription.
3. Observe **`CALLER`** caption, followed by the **`BOT`** NATO confirmation reply:
   > *"I heard Alpha-8-Foxtrot-9-Xray-2. Is that correct?"*
4. Confirm verbally:
   > *"Yes, that is correct."*
5. `conversation-engine` invokes `mcp-crm-server` (`POST /tools/lookup_customer` for `A8F9X2`) and begins speaking the disruption triage prompt for flight **`SW-104`**.

### Step 5: Barge-In Test Script

1. **While the AI bot is still speaking** its `SW-104` weather-cancellation prompt, interrupt mid-sentence by speaking:
   > *"Wait, I need a hotel for tonight and the next available flight."*
2. Observe immediate barge-in behavior in the Softphone UI:
   - Local Web Audio bot playback stops instantaneously.
   - The Activity Log records: `Barge-in interrupt received: local playback buffer flushed.`
3. Pause ~0.5 seconds after finishing your request.
4. `conversation-engine` invokes `mcp-ticket-server` (`POST /tools/finalize_ticket`) and `mcp-telephony-routing` (`POST /tools/transfer_to_human_operator`), then emits `TicketFormFilledEvent` (including the complete spoken transcript) to Kafka.

### Step 6: Warm Operator Handoff & Two-Way Voice Bridge

1. Switch to the **Operator Console** tab (`http://localhost:8082/console/`):
   - Operator presence automatically transitions to **`BUSY`**.
   - **Active Ticket Context** populates automatically with zero manual entry:
     - **Passenger:** `Andres` | **PNR:** `A8F9X2` | **Flight:** `SW-104` | **Reason:** `CANCELED_WEATHER`
     - **Preference:** `NEXT_AVAILABLE` | **Hotel Required:** `YES` | **Skill Queue:** `DISRUPTION_DESK_GOLD`
   - **Spoken Conversation Transcript** displays every **`[BOT]`** and **`[CALLER]`** turn captured during AI triage.
   - **Audio Bridge URL** resolves to `ws://localhost:8080/ws/operators/op-demo-01/calls/<callId>/audio`.
2. Click **Connect Audio Bridge** in the Operator Console and grant microphone permission.
3. Verify the Softphone shows **`HANDOFF_CONNECTED`** in **Live Captions** and speak between both tabs over the live 16 kHz PCM WebSocket bridge.
4. Enter resolution notes (e.g., `"Rebooked on SW-106 and issued hotel voucher"`) and click **Complete Handoff**, then click **End Call** on the Softphone.

---

## 5. Troubleshooting

| Symptom | Likely Cause | Resolution |
| :--- | :--- | :--- |
| **Microphone permission blocked** | Non-`localhost` origin over HTTP (`http://127.0.0.1` or LAN IP) | Always open `http://localhost:8080/softphone/` and `http://localhost:8082/console/` (`localhost` is a secure browser context for `getUserMedia`). |
| **Operator Console cannot connect audio bridge** | `GATEWAY_WS_BASE_URL` pointing to an internal Docker hostname | Verify `GET http://localhost:8082/api/operators/console/config` returns `ws://localhost:8080`. `docker-compose.demo.yml` sets `GATEWAY_WS_BASE_URL=ws://localhost:8080` by default. |
| **Caller hears their own voice echoed immediately** | `GATEWAY_KAFKA_ECHO_ON_ACK=true` enabled | Ensure `GATEWAY_KAFKA_ECHO_ON_ACK=false` (default in `docker-compose.demo.yml`). |
| **`ollama-init` taking several minutes on first boot** | Initial 4.7 GB `llama3.1` pull | Wait for `docker logs -f voicepulse-ollama-init` to complete once (cached in `voicepulse_ollama_data`), or use `make demo DEMO_MODE=hybrid` for instant CPU-friendly voice demos. |
| **`stt-whisper-init` downloading or STT returning `404` on `/v1/audio/transcriptions`** | Initial Whisper model download in progress or missing from `voicepulse_stt_hf_cache` | Monitor first-boot download progress with `docker logs -f voicepulse-stt-whisper-init` (cached in `voicepulse_stt_hf_cache` for subsequent boots) and verify the model is registered via `curl -fsS http://localhost:8000/v1/models`. |
| **Port already in use (`8080`, `8081`, `8082`, `9092`, `6379`, `5432`, or observability `3000`, `9090`, `4317`, `4318`, `8888`, `8889`, `13133`)** | Previous `docker-compose.yml` or `docker-compose.infra.yml` stack still running | Run `make docker-stack-down` / `make docker-infra-down` or `make demo-down` before starting. |
