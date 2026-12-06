# VoicePulse Documentation Hub

> [!NOTE]
> `docs/` is the **Single Source of Truth** for VoicePulse technical documentation. Updates merged to `main` are automatically mirrored to the GitHub Wiki.

## Architecture

- [C4 System Architecture & Container Diagrams](architecture/c4-architecture.md) — Level 1 system context and Level 2 container topology.
- [As-Built Design Patterns Blueprint (Epics 1–7)](architecture/design-patterns-blueprint.md) — GoF, Java 21, Hexagonal, and Epic 7 resilience pattern catalog.
- [Kafka Partitioning & Event Ordering Strategy](architecture/kafka-partitioning-and-ordering.md) — Topic topology, `callId` partition keys, and sequential consumption.
- [Netty Event-Loop Concurrency & Memory Safety](architecture/netty-event-loop-concurrency.md) — Non-blocking I/O, Virtual Thread offloading, and off-heap `ByteBuf` lifecycle.

## Benchmarks

- [Load Test Results & SLO Compliance Report](benchmarks/load-test-results.md) — Measured Gatling throughput, latency percentiles, Netty direct memory, and Kafka lag profiles.

## Domain

- [Disruption Hotline State Machine](domain/disruption-hotline-state-machine.md) — Finite state machine and Java 21 sealed hierarchy for call sessions.
- [Airline Disruption Ticket Schema](domain/disruption-ticket-schema.md) — Structured ticket contract, PostgreSQL 16 JSONB schema, and domain enums.
- [Telephony Invariants & Acoustic Guardrails](domain/telephony-invariants.md) — Audio framing invariants, 25-word brevity rule, and phonetic PNR checks.

## Engineering

- [Automated CHANGELOG.md Maintenance](engineering/changelog-automation.md) — Keep a Changelog 1.1.0 & SemVer 2.0.0 automation on issue close.
- [Live Voice Demo Guide](engineering/live-demo-guide.md) — Turnkey `make demo` setup, sample PNR walkthrough, and barge-in verification.
- [Operational Metrics, SLIs & SLOs](engineering/metrics-and-slos.md) — Telemetry catalog, latency budgets, and service level objectives.
- [Engineering Quality Gates](engineering/quality-gates.md) — ArchUnit boundaries, 600-line ceiling, Spotless, and SpotBugs checks.
- [Release Pipeline & Branch Lifecycle](engineering/release-pipeline.md) — GitFlow branch invariants, release tagging, and `main`-to-`develop` sync.
- [SonarQube Static Analysis Setup](engineering/sonarqube-setup.md) — SonarQube configuration, secrets, and quality gate enforcement.
- [Testing Pyramid & Verification Strategy](engineering/testing-pyramid.md) — Unit, Testcontainers integration, and Netty `PARANOID` leak testing.

## RFCs

- [RFC-0001: Architecture Strategy](rfcs/RFC-0001-VOICEPULSE.md) — High-throughput event-driven voice orchestration platform blueprint.
- [RFC-0002: AI Engineering & Tooling Blueprint](rfcs/RFC-0002-VOICEPULSE.md) — Agentic SDD workflow, quality gates, and automation architecture.
- [RFC-0003: International Airline Disruption Hotline](rfcs/RFC-0003-VOICEPULSE.md) — SkyWay Airlines business scenario and MCP tool boundaries.

## Epic Plans

- [Epic 1: Engineering Foundation & Tooling](plans/epic-1-foundation-plan.md) — Maven multi-module scaffolding, Docker infra, and SDD setup.
- [Epic 2: Ingestion Voice Gateway](plans/epic-2-gateway-plan.md) — Netty WebFlux WebSocket gateway and softphone echo loop.
- [Epic 3: Kafka Event Bus & Worker Pool](plans/epic-3-kafka-plan.md) — High-throughput Kafka streaming and in-order `callId` workers.
- [Epic 4: Hexagonal Conversation Core](plans/epic-4-conversation-plan.md) — Pure domain state machine, VAD, and conversational orchestrator.
- [Epic 5: Runtime MCP Tool Servers](plans/epic-5-mcp-plan.md) — MCP tool integration and structured AI triage synthesis.
- [Epic 6: Operator Handoff & Web Console](plans/epic-6-routing-console-plan.md) — PostgreSQL ticket persistence, Redis presence, and operator console.
- [Epic 7: 10,000 Concurrent Calls & Observability](plans/epic-7-load-observability-plan.md) — Gatling load testing, Prometheus/OTel observability, and tuning.
- [Epic 8: Live Voice Pipeline & End-to-End Stack](plans/epic-8-live-voice-pipeline-plan.md) — Live STT/TTS pipeline, outbound bot audio, and turnkey demo stack.

## Repository Governance

- [AGENTS.md — Engineering Directives](../AGENTS.md) — Inviolable hexagonal architecture, concurrency, and SDD rules.
- [ROADMAP.md — Project Roadmap](../ROADMAP.md) — Delivery status across Epics 1–8.
- [CHANGELOG.md — Release Changelog](../CHANGELOG.md) — Versioned history of VoicePulse changes.
- [README.md — Repository Overview](../README.md) — Quickstart, local setup, and project overview.
