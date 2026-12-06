#!/usr/bin/env bash
set -euo pipefail

# ─────────────────────────────────────────────────────────────────────────────
# VoicePulse — Roadmap Status & Capability Briefing
# ─────────────────────────────────────────────────────────────────────────────

CYAN='\033[0;36m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
RED='\033[0;31m'
BOLD='\033[1m'
DIM='\033[2m'
NC='\033[0m'

PROJECT_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ROADMAP_FILE="${PROJECT_ROOT}/ROADMAP.md"

if [ ! -f "$ROADMAP_FILE" ]; then
  printf "${RED}❌ Error: ROADMAP.md not found at %s${NC}\n" "$ROADMAP_FILE" >&2
  exit 1
fi

printf "\n${CYAN}══════════════════════════════════════════════════════════════════════════${NC}\n"
printf "${CYAN}  ${BOLD}VoicePulse — Executive Roadmap Status & Capability Briefing${NC}\n"
printf "${CYAN}══════════════════════════════════════════════════════════════════════════${NC}\n\n"

# 1. Git Context
BRANCH="$(git -C "$PROJECT_ROOT" branch --show-current 2>/dev/null || echo "detached")"
LATEST_COMMIT="$(git -C "$PROJECT_ROOT" log -1 --pretty=format:"%h - %s (%cr)" 2>/dev/null || echo "unknown")"
DIRTY_COUNT="$(git -C "$PROJECT_ROOT" status --porcelain 2>/dev/null | wc -l | tr -d ' ')"

printf "${BOLD}📌 Repository & Branch State${NC}\n"
printf "  ${DIM}• Active Branch:${NC}  ${BLUE}%s${NC}\n" "$BRANCH"
printf "  ${DIM}• Latest Commit:${NC}  %s\n" "$LATEST_COMMIT"
if [ "$DIRTY_COUNT" -gt 0 ]; then
  printf "  ${DIM}• Working Tree:${NC}   ${YELLOW}%s modified/untracked file(s)${NC}\n" "$DIRTY_COUNT"
else
  printf "  ${DIM}• Working Tree:${NC}   ${GREEN}Clean (zero uncommitted changes)${NC}\n"
fi
printf "\n"

# 2. Roadmap Milestone Overview
printf "${BOLD}🗺️ Master Roadmap Epics (${ROADMAP_FILE##*/})${NC}\n"
printf "──────────────────────────────────────────────────────────────────────────\n"

awk '
BEGIN { in_table = 0 }
/^\|[[:space:]]*\*\*Epic/ {
  in_table = 1
  # Split columns
  split($0, parts, "|")
  epic = parts[2]
  title = parts[3]
  status = parts[5]

  # Clean markdown formatting
  gsub(/^[[:space:]]+|[[:space:]]+$/, "", epic)
  gsub(/^[[:space:]]+|[[:space:]]+$/, "", title)
  gsub(/^[[:space:]]+|[[:space:]]+$/, "", status)
  gsub(/\*\*/, "", epic)
  gsub(/\*\*/, "", title)
  gsub(/\*\*/, "", status)

  # Status badge color
  if (status ~ /Completed/) {
    badge = "\033[0;32m[COMPLETED]\033[0m"
  } else if (status ~ /Next|Active|In Progress/) {
    badge = "\033[1;33m[NEXT UP]  \033[0m"
  } else {
    badge = "\033[2m[PLANNED]  \033[0m"
  }

  printf "  %-12s %s  %s\n", badge, epic, title
}
in_table && /^---/ { in_table = 0 }
' "$ROADMAP_FILE"

printf "──────────────────────────────────────────────────────────────────────────\n\n"

# 3. Current Platform Capabilities (Plain English)
printf "${BOLD}🚀 Current Platform Capabilities (What Works Today)${NC}\n"
printf "  ${GREEN}✓${NC} ${BOLD}16 kHz Audio Ingestion Gateway:${NC} Non-blocking Netty WebFlux WebSocket at\n"
printf "    ${CYAN}ws://localhost:8080/ws/calls/{callId}/audio${NC} with strict frame validation (<64 KB).\n"
printf "  ${GREEN}✓${NC} ${BOLD}Browser Softphone Playground:${NC} Responsive HTML5 UI with AudioWorklet downsampling\n"
printf "    to 16 kHz Mono PCM, live VU meter, and connection state HUD at ${CYAN}http://localhost:8080/softphone/index.html${NC}.\n"
printf "  ${GREEN}✓${NC} ${BOLD}Distributed Kafka Event Fabric:${NC} KRaft Kafka streaming with high-throughput custom\n"
printf "    zero-allocation binary serializers on ${CYAN}telephony.calls.raw${NC} and strict ${CYAN}callId${NC} partition affinity.\n"
printf "  ${GREEN}✓${NC} ${BOLD}Ordered Worker Pool Consumer:${NC} Monotonic sequence ordering per call in ${CYAN}conversation-engine${NC}\n"
printf "    with dead-letter queue (${CYAN}telephony.calls.dlq${NC}) fallback and backpressure protection.\n"
printf "  ${GREEN}✓${NC} ${BOLD}Hexagonal Conversation Core, VAD & Barge-In:${NC} Pure Java 21 sealed ${CYAN}CallSessionState${NC} FSM,\n"
printf "    <1ms RMS ${CYAN}VoiceActivityDetector${NC}, 500ms trailing silence turn detection, NATO phonetic PNR verifier,\n"
printf "    25-word brevity guardrail, <50ms ${CYAN}BargeInInterrupt${NC} control signaling, and ${CYAN}MockLlmConversationProcessor${NC}.\n"
printf "  ${GREEN}✓${NC} ${BOLD}Runtime MCP Tool Servers & AI Triage:${NC} Outbound adapters for ${CYAN}mcp-crm-server${NC},\n"
printf "    ${CYAN}mcp-ticket-server${NC}, and ${CYAN}mcp-telephony-routing${NC} over Virtual Threads with MapStruct mappers,\n"
printf "    ${CYAN}SkillGroupRoutingPolicy${NC}, ${CYAN}telephony.tickets.intent${NC} Kafka publisher, and dual-mode LLM synthesis.\n"
printf "  ${GREEN}✓${NC} ${BOLD}Operator Handoff, Redis Presence & Web Console:${NC} Spring Data JDBC PostgreSQL ticket/audit\n"
printf "    persistence, Spring Data Redis presence/heartbeats & priority queues, automated assignment engine,\n"
printf "    Operator Web Console (${CYAN}http://localhost:8082/console/index.html${NC}), and live WS audio bridge.\n"
printf "  ${GREEN}✓${NC} ${BOLD}Observability, 10k-Call Load Testing & Hardening:${NC} Actuator ${CYAN}/actuator/prometheus${NC} & Decorator metering,\n"
printf "    OpenTelemetry W3C ${CYAN}traceparent${NC} propagation, full-stack Compose (Prometheus, Grafana, OTel Collector),\n"
printf "    Gatling WebSocket load suite, Netty/Kafka/Virtual-Thread hardening, and ${CYAN}make load-smoke${NC} gate.\n"
printf "  ${GREEN}✓${NC} ${BOLD}Live Voice Pipeline (STT/TTS), Bot Audio Return & Demo Stack:${NC} Virtual-Thread ${CYAN}SpeechToTextPort${NC},\n"
printf "    interruptible ${CYAN}TextToSpeechPort${NC}, ${CYAN}telephony.calls.outbound${NC} 20 ms PCM return with barge-in/bridge\n"
printf "    preemption, Softphone live captions, and turnkey ${CYAN}make demo${NC} stack.\n"
printf "  ${GREEN}✓${NC} ${BOLD}Zero Memory Leaks:${NC} Explicit ${CYAN}ByteBuf${NC} reference counting release verified with Netty PARANOID leak detection.\n\n"

# 4. Limitations & Testing Context
printf "${BOLD}⚠️ Platform Limitations & Testing Context${NC}\n"
printf "  ${YELLOW}•${NC} All 8 roadmap epics are completed; run ${CYAN}make demo${NC} (${CYAN}DEMO_MODE=local|hybrid|mock|cloud${NC}) to exercise\n"
printf "    the full live voice loop from Softphone (${CYAN}:8080${NC}) to Operator Console (${CYAN}:8082${NC}).\n"
printf "  ${YELLOW}•${NC} ${BOLD}Why Epics 3–5 are verified headlessly:${NC} Distributed Kafka streaming, VAD state machines, and MCP\n"
printf "    tool orchestration run as asynchronous backend services verified via Testcontainers and WireMock,\n"
printf "    while Epics 2, 6, and 8 connect those backends to live browser UIs (Softphone on :8080 and Operator Console on :8082).\n\n"

# 5. Playbook Verification Commands
printf "${BOLD}🧪 Quick Verification Playbook${NC}\n"
printf "  ${DIM}• Fast Quality Gate (Spotless + ArchUnit):${NC}\n"
printf "    ${CYAN}make fast-check${NC}\n"
printf "  ${DIM}• Full Pre-PR Analysis (ArchUnit, 600-line ceiling, Spotless, SpotBugs):${NC}\n"
printf "    ${CYAN}make pre-pr${NC}\n"
printf "  ${DIM}• Launch Edge Gateway (Softphone Loopback) or Full Routing Stack:${NC}\n"
printf "    ${CYAN}./mvnw spring-boot:run -pl edge-gateway-service${NC}  ->  ${BLUE}http://localhost:8080/softphone/index.html${NC}\n"
printf "    ${CYAN}./mvnw spring-boot:run -pl routing-handoff-service${NC}  ->  ${BLUE}http://localhost:8082/console/index.html${NC}\n"
printf "  ${DIM}• Run Epic 6 Multi-Module End-to-End Handoff & Audio Bridge Integration Test:${NC}\n"
printf "    ${CYAN}./mvnw test -pl routing-handoff-service -Dtest=EndToEndOperatorHandoffIntegrationTest -Dio.netty.leakDetection.level=PARANOID${NC}\n"
printf "  ${DIM}• Run Epic 3 Kafka Distributed Streaming Integration Tests:${NC}\n"
printf "    ${CYAN}./mvnw test -pl conversation-engine -Dtest=KafkaStreamingPipelineIntegrationTest,KafkaDeadLetterQueueIntegrationTest -Dio.netty.leakDetection.level=PARANOID${NC}\n"
printf "  ${DIM}• Run Epic 4 End-to-End Conversational Dialog & Barge-In Integration Test:${NC}\n"
printf "    ${CYAN}./mvnw test -pl conversation-engine -Dtest=EndToEndConversationDialogIntegrationTest -Dio.netty.leakDetection.level=PARANOID${NC}\n"
printf "  ${DIM}• Run Epic 7 Load Smoke & Prometheus Verification Gate:${NC}\n"
printf "    ${CYAN}make load-smoke${NC}\n"
printf "  ${DIM}• Launch & Verify Epic 8 Turnkey Live Voice Demo Stack:${NC}\n"
printf "    ${CYAN}make demo && make verify-demo${NC}\n"
printf "  ${DIM}• Run Epic 8 Live Voice Pipeline End-to-End Integration Test:${NC}\n"
printf "    ${CYAN}./mvnw test -pl routing-handoff-service -Dtest=EndToEndLiveVoicePipelineIntegrationTest -Dio.netty.leakDetection.level=PARANOID${NC}\n"
printf "  ${DIM}• Refresh Local AI Knowledge Graphs & RAG:${NC}\n"
printf "    ${CYAN}make knowledge-update${NC}\n\n"
