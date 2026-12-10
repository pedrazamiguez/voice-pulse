# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Fixed
- fix(infra): auto-pull Whisper STT model on demo startup for local and hybrid modes ([#228](https://github.com/pedrazamiguez/voice-pulse/issues/228))
- fix(audio-pipeline): resolve Chrome AudioWorklet stall, Safari AudioContext gesture loss, and CPU STT timeouts ([#229](https://github.com/pedrazamiguez/voice-pulse/issues/229))
- fix(audio-pipeline): prevent OperatorRerouteSignal from preempting closing HandoffReady TTS audio ([#232](https://github.com/pedrazamiguez/voice-pulse/issues/232))
- fix(audio-pipeline): eliminate first-call outbound microphone stall in browser softphone and operator console ([#234](https://github.com/pedrazamiguez/voice-pulse/issues/234))
- fix(handoff): eliminate silent operator presence expiry on transfer and add caller audio feedback on queue and completion ([#235](https://github.com/pedrazamiguez/voice-pulse/issues/235))

## [1.0.0] - 2026-12-07
### Added
- feat(infra): add optional observability profile to docker-compose.demo.yml ([#211](https://github.com/pedrazamiguez/voice-pulse/issues/211))
- feat(console): add completed disruption tickets history panel and auto-hangup signaling ([#217](https://github.com/pedrazamiguez/voice-pulse/issues/217))

### Fixed
- fix(routing): deterministically release non-text WebSocket buffers in operator console handler ([#206](https://github.com/pedrazamiguez/voice-pulse/issues/206))
- fix(conversation): harden AcousticPnrVerifier conversational tolerance and mock PNR extraction ([#209](https://github.com/pedrazamiguez/voice-pulse/issues/209))
- fix(gateway): separate softphone RTT measurement from TTS playback and speak handoff confirmation ([#210](https://github.com/pedrazamiguez/voice-pulse/issues/210))

### Tooling & Infrastructure
- ci(release): enforce minor/non-downgrading develop snapshot bumps and hotfix patch versioning ([#214](https://github.com/pedrazamiguez/voice-pulse/issues/214))
- chore(showcase): demo readiness, voice UX polish, and observability integration ([#207](https://github.com/pedrazamiguez/voice-pulse/issues/207))

### Documentation
- docs(readme): align Operator Console label in README architecture diagram ([#212](https://github.com/pedrazamiguez/voice-pulse/issues/212))

## [0.10.0] - 2026-12-06
### Added
- feat(voice-pipeline): wire CallStarted/CallTerminated signaling and outbound TTS audio envelope ([#171](https://github.com/pedrazamiguez/voice-pulse/issues/171))
- feat(conversation): implement VAD speech frame buffering and Virtual-Thread STT adapter ([#172](https://github.com/pedrazamiguez/voice-pulse/issues/172))
- feat(conversation): implement interruptible TTS synthesis and outbound Kafka PCM streaming ([#173](https://github.com/pedrazamiguez/voice-pulse/issues/173))
- feat(gateway): stream outbound bot TTS audio to caller WebSocket with barge-in and bridge preemption ([#174](https://github.com/pedrazamiguez/voice-pulse/issues/174))
- feat(voice-pipeline): propagate live spoken transcripts to TicketFormFilledEvent and add softphone captions ([#175](https://github.com/pedrazamiguez/voice-pulse/issues/175))
- feat(demo): add turnkey local voice demo stack (MCP + STT/TTS/LLM) and live voice E2E suite ([#176](https://github.com/pedrazamiguez/voice-pulse/issues/176))

### Changed
- perf(load-test): harden end-to-end latency visibility, soak stability, and multi-node benchmarking ([#195](https://github.com/pedrazamiguez/voice-pulse/issues/195))
- Epic 8: Live Voice Pipeline (STT/TTS), Bot Audio Return & End-to-End Demo Stack ([#170](https://github.com/pedrazamiguez/voice-pulse/issues/170))

## [0.9.0] - 2026-12-01
### Added
- feat(observability): add Actuator Prometheus baseline, Decorator metering, and SLI instrumentation ([#161](https://github.com/pedrazamiguez/voice-pulse/issues/161))
- feat(observability): add OpenTelemetry distributed tracing across WebSockets, Kafka, and persistence ([#163](https://github.com/pedrazamiguez/voice-pulse/issues/163))
- feat(infra): containerize full VoicePulse stack with Prometheus, Grafana, and OTel Collector ([#164](https://github.com/pedrazamiguez/voice-pulse/issues/164))
- feat(load-test): build Gatling 10,000-call concurrent WebSocket load simulation ([#165](https://github.com/pedrazamiguez/voice-pulse/issues/165))

### Changed
- perf(platform): tune Netty direct memory, Kafka partitioning, and Virtual Thread concurrency under load ([#166](https://github.com/pedrazamiguez/voice-pulse/issues/166))
- Epic 7: 10,000 Concurrent Calls Load Testing, Observability & Performance Hardening ([#159](https://github.com/pedrazamiguez/voice-pulse/issues/159))

### Tooling & Infrastructure
- ci(workflows): upgrade GitHub Actions to Node 24 compatible versions ([#184](https://github.com/pedrazamiguez/voice-pulse/issues/184))
- ci(docs): automate documentation sync to GitHub Wiki ([#182](https://github.com/pedrazamiguez/voice-pulse/issues/182))

### Documentation
- docs(architecture): publish load benchmark report, CI smoke load gate, and as-built design patterns blueprint ([#167](https://github.com/pedrazamiguez/voice-pulse/issues/167))

## [0.8.0] - 2026-11-15
### Added
- feat(routing): define pure domain handoff models, ports, and OperatorRerouteSignal ([#142](https://github.com/pedrazamiguez/voice-pulse/issues/142))
- feat(routing): implement PostgreSQL 16 ticket and handoff audit persistence adapter ([#143](https://github.com/pedrazamiguez/voice-pulse/issues/143))
- feat(routing): implement reactive Redis 7 operator presence, heartbeats, and priority queues ([#144](https://github.com/pedrazamiguez/voice-pulse/issues/144))
- feat(routing): implement Kafka ticket intent consumer, assignment coordinator, and reroute publisher ([#145](https://github.com/pedrazamiguez/voice-pulse/issues/145))
- feat(routing): implement Operator Web Console UI and reactive ticket/transcript dispatch ([#146](https://github.com/pedrazamiguez/voice-pulse/issues/146))
- feat(gateway): implement bot-to-human WebSocket audio bridge and multi-module handoff E2E test ([#147](https://github.com/pedrazamiguez/voice-pulse/issues/147))

### Changed
- refactor(routing): migrate PostgreSQL persistence adapter from raw JdbcTemplate SQL to Spring Data ([#151](https://github.com/pedrazamiguez/voice-pulse/issues/151))
- refactor(routing): replace low-level Redis template marshaling with typed Spring Data Redis abstractions ([#153](https://github.com/pedrazamiguez/voice-pulse/issues/153))
- Epic 6: Operator Handoff, Redis Presence & Web Console ([#140](https://github.com/pedrazamiguez/voice-pulse/issues/140))

## [0.7.0] - 2026-11-14
### Added
- feat(conversation): define pure domain MCP tool models, outbound ports, and TicketFormFilledEvent ([#122](https://github.com/pedrazamiguez/voice-pulse/issues/122))
- feat(conversation): implement mcp-crm-server adapter, MapStruct mapper, and customer lookup client ([#123](https://github.com/pedrazamiguez/voice-pulse/issues/123))
- feat(conversation): implement mcp-ticket-server adapter and Kafka ticket intent publisher ([#124](https://github.com/pedrazamiguez/voice-pulse/issues/124))
- feat(conversation): implement mcp-telephony-routing adapter and priority skill group resolver ([#125](https://github.com/pedrazamiguez/voice-pulse/issues/125))
- feat(conversation): implement dual-mode AI triage synthesis and MCP tool orchestration ([#126](https://github.com/pedrazamiguez/voice-pulse/issues/126))
- test(conversation): implement end-to-end MCP tool servers and Kafka ticket intent integration test ([#127](https://github.com/pedrazamiguez/voice-pulse/issues/127))

### Changed
- Epic 5: Runtime MCP Tool Servers & AI Triage Synthesis ([#128](https://github.com/pedrazamiguez/voice-pulse/issues/128))

## [0.6.0] - 2026-11-11
### Tooling & Infrastructure
- ci(release): eliminate manual workflow approval gate on automated release and sync PRs ([#116](https://github.com/pedrazamiguez/voice-pulse/issues/116))

## [0.5.0] - 2026-11-10
### Added
- feat(ai-workflow): introduce vp-manage-roadmap skill for project progress briefing, testing guidance, and roadmap governance ([#94](https://github.com/pedrazamiguez/voice-pulse/issues/94))
- feat(conversation): implement pure domain CallSession state machine and sealed states ([#99](https://github.com/pedrazamiguez/voice-pulse/issues/99))
- feat(conversation): implement real-time voice activity detection and trailing silence evaluator ([#100](https://github.com/pedrazamiguez/voice-pulse/issues/100))
- feat(conversation): implement acoustic NATO phonetic PNR verifier and 25-word brevity guardrail ([#101](https://github.com/pedrazamiguez/voice-pulse/issues/101))
- feat(conversation): implement real-time barge-in detection and Kafka control signaling dispatcher ([#102](https://github.com/pedrazamiguez/voice-pulse/issues/102))
- feat(conversation): implement deterministic mock LLM conversation engine and disruption ticket assembler ([#103](https://github.com/pedrazamiguez/voice-pulse/issues/103))
- test(conversation): implement end-to-end conversational dialog and barge-in integration test with Testcontainers ([#104](https://github.com/pedrazamiguez/voice-pulse/issues/104))

### Changed
- Epic 4: Hexagonal Conversation Core, VAD & State Machine ([#105](https://github.com/pedrazamiguez/voice-pulse/issues/105))

## [0.4.0] - 2026-11-10
### Added
- feat(kafka): define domain audio event envelopes, control schemas, and binary serializers ([#63](https://github.com/pedrazamiguez/voice-pulse/issues/63))
- feat(tooling): overhaul vp-start-issue definition of done with automated PR creation and CI verification gate ([#74](https://github.com/pedrazamiguez/voice-pulse/issues/74))
- feat(arch): standardize object mapping with MapStruct and establish agent directives ([#73](https://github.com/pedrazamiguez/voice-pulse/issues/73))
- feat(tooling): establish testing standards with Instancio, Mockito, Awaitability, and enforce import hygiene ([#77](https://github.com/pedrazamiguez/voice-pulse/issues/77))
- feat(gateway): implement reactive KafkaAudioFramePublisher adapter with partition key mandate ([#64](https://github.com/pedrazamiguez/voice-pulse/issues/64))
- feat(infra): provision Kafka KRaft streaming topics, dead-letter queue, and reactive backpressure ([#65](https://github.com/pedrazamiguez/voice-pulse/issues/65))
- feat(conversation): implement in-order sequential Kafka worker pool and monotonic sequence verifier ([#66](https://github.com/pedrazamiguez/voice-pulse/issues/66))
- test(kafka): implement end-to-end multi-module Kafka streaming integration test with Testcontainers ([#67](https://github.com/pedrazamiguez/voice-pulse/issues/67))

### Changed
- refactor(tooling): introduce Lombok for infrastructure logging and constructor injection with domain purity guardrails ([#59](https://github.com/pedrazamiguez/voice-pulse/issues/59))
- refactor(gateway): decompose LoopbackAudioEchoAdapter and extract dedicated telemetry tracker and URI parser ([#85](https://github.com/pedrazamiguez/voice-pulse/issues/85))
- Epic 3: High-Throughput Kafka Event Bus & In-Order Worker Pool ([#68](https://github.com/pedrazamiguez/voice-pulse/issues/68))

### Fixed
- fix(ci): resolve webhook race condition and unhandled 422 errors in branch provisioning workflow ([#87](https://github.com/pedrazamiguez/voice-pulse/issues/87))

### Tooling & Infrastructure
- ci(tooling): automate dependency updates with versions-maven-plugin and weekly PR workflow ([#78](https://github.com/pedrazamiguez/voice-pulse/issues/78))

## [0.3.0] - 2026-11-08
### Added
- feat(gateway): define domain models, audio frame records, and hexagonal ports ([#23](https://github.com/pedrazamiguez/voice-pulse/issues/23))
- feat(ai-workflow): add vp-review-pr skill for automated PR compliance and plan validation ([#51](https://github.com/pedrazamiguez/voice-pulse/issues/51))
- feat(gateway): implement reactive Netty AudioWebSocketHandler with ByteBuf memory safety ([#24](https://github.com/pedrazamiguez/voice-pulse/issues/24))
- feat(softphone): implement browser AudioWorklet PCM downsampler and WebSocket client UI ([#25](https://github.com/pedrazamiguez/voice-pulse/issues/25))
- feat(gateway): implement loopback audio echo adapter with RTT latency tracking ([#26](https://github.com/pedrazamiguez/voice-pulse/issues/26))
- test(gateway): implement end-to-end WebSocket audio integration test with Paranoid leak check ([#27](https://github.com/pedrazamiguez/voice-pulse/issues/27))

### Changed
- Epic 2: Ingestion Voice Gateway & Softphone Echo Loop ([#20](https://github.com/pedrazamiguez/voice-pulse/issues/20))

### Tooling & Infrastructure
- ci(changelog): exclude release lifecycle issues from automated changelog updates ([#49](https://github.com/pedrazamiguez/voice-pulse/issues/49))

## [0.2.0] - 2026-11-08

### Fixed
- fix(release): remove version prompt from template and drop legacy VP prefix from PR titles ([#42](https://github.com/pedrazamiguez/voice-pulse/pull/42))
- fix(release): make release workflows trigger reliably on PR merge and remove skip-ci tags ([#44](https://github.com/pedrazamiguez/voice-pulse/pull/44))

## [0.1.0] - 2026-11-08

### Added
- feat(arch): initial project scaffolding and hexagonal architecture foundation ([#1](https://github.com/pedrazamiguez/voice-pulse/issues/1))
- feat(qa): implement archunit architectural guardrails & spotless formatting ([#2](https://github.com/pedrazamiguez/voice-pulse/issues/2))
- feat(infra): provision local infrastructure with compose & testcontainers ([#3](https://github.com/pedrazamiguez/voice-pulse/issues/3))
- feat(dx): implement dev-cli for unified environment management ([#4](https://github.com/pedrazamiguez/voice-pulse/issues/4))
- feat(ai): define rig-core client adapter & gemini 2.5 flash integration ([#5](https://github.com/pedrazamiguez/voice-pulse/issues/5))
- feat(ai): implement deepseek-r1:7b fallback provider with testcontainers ([#6](https://github.com/pedrazamiguez/voice-pulse/issues/6))
- feat(rag): scaffold fastembed-rs native vector embedding provider ([#7](https://github.com/pedrazamiguez/voice-pulse/issues/7))
- feat(tooling): configure Maven Wrapper for deterministic builds ([#15](https://github.com/pedrazamiguez/voice-pulse/issues/15))
- feat(ai-workflow): introduce vp-follow-up skill for in-flight scope amendments and post-merge follow-ups ([#34](https://github.com/pedrazamiguez/voice-pulse/issues/34))
- feat(ai-workflow): automate AI knowledge index synchronization across agent workflow and CLI ([#35](https://github.com/pedrazamiguez/voice-pulse/issues/35))

### Tooling & Infrastructure
- ci: configure GitHub Actions CI pipeline ([#8](https://github.com/pedrazamiguez/voice-pulse/issues/8))
- ci(sonar): integrate SonarQube static analysis and quality gates ([#28](https://github.com/pedrazamiguez/voice-pulse/issues/28))
- ci(changelog): automate CHANGELOG.md updates upon issue completion ([#29](https://github.com/pedrazamiguez/voice-pulse/issues/29))
- ci(release): implement automated release pipeline, branch enforcement, and post-release sync ([#32](https://github.com/pedrazamiguez/voice-pulse/issues/32))
- ci(release): configure issue templates with auto-labeling and event trigger support ([#37](https://github.com/pedrazamiguez/voice-pulse/issues/37))
