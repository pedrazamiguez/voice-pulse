# As-Built Design Patterns Blueprint (Epics 1–7)

> [!IMPORTANT]
> **Source of Truth:** Catalogs the verified, as-built Gang of Four (GoF), Java 21, Hexagonal Architecture, and Epic 7 concurrency/resilience design patterns implemented across all five VoicePulse modules (`shared-kernel`, `edge-gateway-service`, `conversation-engine`, `routing-handoff-service`, and `load-generator`).

---

## 1. Architectural Pattern Map

VoicePulse enforces **Strict Hexagonal Architecture (Ports & Adapters)** across every microservice. Domain cores remain 100% pure Java 21 (zero Spring, Netty, Kafka, Jackson, JPA, or Lombok imports), while infrastructure adapters compose GoF behavioral and structural patterns around outbound and inbound ports.

```mermaid
flowchart LR
    subgraph PrimaryAdapters ["Primary Adapters (Inbound)"]
        WS["WebSocket & REST Handlers"]
        KC["Kafka Consumers"]
    end

    subgraph DomainCore ["Pure Java 21 Domain Core"]
        UC["Inbound Ports (*UseCase)"]
        FSM["Sealed State Machines & Records"]
        OUT["Outbound Ports (*Port)"]
    end

    subgraph SecondaryAdapters ["Secondary Adapters (Outbound)"]
        DEC["@Primary Instrumentation Decorators"]
        STRAT["@ConditionalOnProperty Strategies"]
        MAP["MapStruct Mappers"]
        FALL["@Fallback Null Objects"]
    end

    WS --> UC
    KC --> UC
    UC --> FSM
    FSM --> OUT
    OUT --> DEC
    DEC --> STRAT
    DEC -.->|"No active bean"| FALL
    STRAT --> MAP
```

---

## 2. Strategy Pattern (Runtime Port Selection)

Runtime-swappable strategies allow VoicePulse to operate in isolated loopback/mock modes for CI and local development or full distributed Kafka/Live-LLM modes in production, without altering domain orchestration.

| Port Interface | Module | Concrete Strategies | Selection Mechanism |
| :--- | :--- | :--- | :--- |
| `AudioFramePublisherPort` | `edge-gateway-service` | `KafkaAudioFramePublisher` (`kafka`) vs. `LoopbackAudioPublisherAdapter` (`loopback`) | `@ConditionalOnProperty(name = "voicepulse.gateway.audio-publisher")` |
| `ConversationDialogProcessorPort` | `conversation-engine` | `MockLlmConversationProcessor` (`mock`) vs. `LiveLlmConversationProcessor` (`live`) | `@ConditionalOnProperty(name = "voicepulse.conversation.ai.mode")` |
| `LoadConfigSourcePort` | `load-generator` | `PropertiesLoadConfigAdapter` (classpath + JVM sysprop + env precedence) | Constructor-injected into `LoadPlanService` |

---

## 3. State Pattern (Java 21 Sealed Interface FSMs)

Immutable domain aggregates and polymorphic protocol envelopes are modeled as Java 21 `sealed interface` hierarchies with exhaustive pattern matching (`switch`) and `record` permits.

| Sealed Hierarchy | Module & Package | Permitted States / Variants | Governing Invariant |
| :--- | :--- | :--- | :--- |
| `CallSessionState` | `edge-gateway-service` (`domain.model`) | `Connected`, `Streaming`, `Bridged`, `Closed` | `CallSession` validates transitions and buffer release on `Closed`. |
| `BridgeAuthorizationStatus` | `edge-gateway-service` (`domain.model`) | `Pending`, `Authorized`, `Rejected` | Guards caller-to-operator WebSocket audio bridging. |
| `CallSessionState` | `conversation-engine` (`domain.statemachine`) | `Connected`, `CollectingPassengerDetails`, `AwaitingBookingConfirmation`, `HandoffReady`, `Terminated` | `ConversationSession` enforces 25-word brevity & phonetic PNR confirmation. |
| `TrailingSilenceState` | `conversation-engine` (`domain.vad`) | `Silent`, `Speaking`, `TrailingSilence` | `TrailingSilenceEvaluator` tracks VAD speech-to-silence turn boundaries. |
| `HandoffLifecycleState` | `routing-handoff-service` (`domain.model`) | `Queued`, `Offered`, `Claimed`, `Completed`, `Rerouted` | Drives PostgreSQL + Redis + WebSocket operator handoff lifecycle. |
| `CallControlEnvelope` | `shared-kernel` (`event`) | `CallStarted`, `CallTerminated`, `BargeInInterrupt`, `BackpressureSignal`, `OperatorRerouteSignal` | Exhaustive `switch` serialization in `CallControlEnvelopeSerializer`. |
| `LoadProfilePreset` | `load-generator` (`domain.model`) | `Smoke`, `StormSurge`, `Custom` | Resolves Gatling concurrency, ramp, duration, and SLO budgets. |

```mermaid
stateDiagram-v2
    [*] --> Connected
    Connected --> CollectingPassengerDetails: CallStarted
    CollectingPassengerDetails --> AwaitingBookingConfirmation: PNR + Flight Captured
    AwaitingBookingConfirmation --> HandoffReady: Phonetic PNR Confirmed
    CollectingPassengerDetails --> Terminated: CallTerminated
    AwaitingBookingConfirmation --> Terminated: CallTerminated
    HandoffReady --> Terminated: CallTerminated
    Terminated --> [*]
```

---

## 4. Decorator Pattern (`@Primary` Instrumentation & Tracing)

Cross-cutting observability (Micrometer metrics, latency histograms, and OpenTelemetry W3C tracing) is layered transparently over domain ports via `@Primary` Spring decorators. Domain services remain unaware of metrics or tracing SDKs.

| Decorated Port | Decorator Class | Module | Purpose |
| :--- | :--- | :--- | :--- |
| `AudioFramePublisherPort` | `MeteringAudioPublisherDecorator` | `edge-gateway-service` | Records `voicepulse_audio_publisher_dispatch_seconds` & frame outcomes. |
| `AudioPlaybackControlPort` | `MeteringAudioPlaybackControlDecorator` | `edge-gateway-service` | Meters barge-in purge and playback control latency. |
| `AudioFramePublisherPort` | `TracingAudioPublisherDecorator` | `edge-gateway-service` | Injects sampled W3C `traceparent` spans into outbound audio frames. |
| `ConversationDialogProcessorPort` | `MeteringConversationDialogDecorator` | `conversation-engine` | Records `voicepulse_llm_inference_seconds` and TTFA distributions. |
| `CallControlDispatcherPort` | `MeteringCallControlDispatcherDecorator` | `conversation-engine` | Meters outbound Kafka control signal dispatches. |
| `ConversationDialogProcessorPort` | `TracingConversationDialogDecorator` | `conversation-engine` | Creates child OTel spans around AI triage turns. |
| `TicketPersistencePort` | `TracingTicketPersistenceDecorator` | `routing-handoff-service` | Wraps JDBC/PostgreSQL ticket persistence in OTel spans. |

---

## 5. Factory Method & Assembler Pattern

Domain aggregates encapsulate construction invariants using static factory methods and dedicated assemblers:

- `CallSession.start(CallSessionId, Instant)` (`edge-gateway-service`, `domain.model`): Initializes a `Connected` gateway session with validated non-null identifiers and monotonic sequence state.
- `ConversationSession.start(CallSessionId, Instant)` (`conversation-engine`, `domain.statemachine`): Bootstraps a pure domain conversation state machine in `Connected` state.
- `DisruptionTicketAssembler` (`conversation-engine`, `domain.model`): Incrementally compiles and validates `AirlineDisruptionTicket` fields (`passengerName`, 6-character `Pnr`, `FlightNumber`, `DisruptionReason`, `RebookingPreference`, `hotelRequired`, `specialAssistance`) before MCP submission.

---

## 6. Null Object Pattern (`@Fallback` Adapters)

To guarantee safe Spring context startup when optional infrastructure adapters are disabled (e.g., loopback CI mode or isolated slice tests), VoicePulse prohibits anonymous lambdas in `@Configuration` classes and instead declares top-level `@Component` + `@Fallback` Null Object implementations under `infrastructure.fallback`:

| Module | `infrastructure.fallback` Null Object Implementations |
| :--- | :--- |
| `edge-gateway-service` | `NoOpSessionBackpressurePort`, `NoOpOperatorAudioBridgePort` (plus `NoOpWebSocketTraceBridge` in `infrastructure.tracing`) |
| `conversation-engine` | `NoOpProcessAudioChunkUseCase`, `NoOpProcessCallControlUseCase`, `NoOpCallControlDispatcherPort`, `NoOpConversationDialogProcessorPort`, `NoOpConversationStatePublisherPort`, `NoOpCustomerLookupPort`, `NoOpOperatorRoutingPort`, `NoOpTicketIntentPublisherPort` |
| `routing-handoff-service` | `NoOpClaimQueuedCallUseCase`, `NoOpCompleteHandoffUseCase`, `NoOpInspectRoutingQueueUseCase`, `NoOpManageOperatorPresenceUseCase`, `NoOpProcessTicketIntentUseCase`, `NoOpAudioRerouteSignalPort`, `NoOpOperatorDispatchPort`, `NoOpOperatorPresencePort`, `NoOpPriorityCallQueuePort`, `NoOpTicketPersistencePort` |

---

## 7. Adapter & MapStruct Mapper Pattern

All structural transformations between external transport DTOs (MCP JSON, PostgreSQL JPA/JDBC entities, Redis payloads, WebSocket console DTOs) and pure domain records use compile-time MapStruct interfaces (`@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)`) in `infrastructure.<adapter>.mapper`:

- **Conversation Engine MCP Mappers:** `McpCrmMapper`, `McpRoutingMapper`, `McpTicketMapper` (`infrastructure.mcp.mapper`), and `DisruptionTicketMapper` (`infrastructure.ai.mcp.mapper`).
- **Routing & Handoff Mappers:** `TicketPersistenceMapper` (`infrastructure.persistence.mapper`), `RedisRoutingMapper` (`infrastructure.redis.mapper`), and `OperatorConsoleMapper` (`infrastructure.ws.mapper`).
- **Prohibition of Runtime Reflection:** Inline `new ObjectMapper()` and `objectMapper.convertValue(...)` are banned in hot paths to prevent GC churn.

---

## 8. Epic 7 Concurrency, Backpressure & Memory-Safety Patterns

| Pattern | Implementation | Module | Invariant Enforced |
| :--- | :--- | :--- | :--- |
| **Pinned Keyed Worker Pool** | `PinnedAudioWorkerPool` + `SessionSequenceTracker` + `MonotonicSequenceVerifier` | `conversation-engine` | Deterministic `callId` hash-partitioned Virtual Thread / worker affinity with monotonic sequence validation. |
| **Adaptive Backpressure** | `WorkerBackpressureMonitor` + `PinnedWorkerRejectionHandler` | `conversation-engine` | Emits `BackpressureSignal` over `telephony.calls.control` when worker queue depth crosses high/low watermarks. |
| **Zero-Leak Netty Buffer Release** | `NettyBufferReleaser` + `PooledByteBufAllocator` + `NettyAllocatorMetricsBinder` | `edge-gateway-service` | Guarantees `ReferenceCountUtil.release()` / `DataBufferUtils.release()` in `finally` blocks, verified under `-Dio.netty.leakDetection.level=PARANOID`. |
| **Virtual Thread JDBC Offloading** | `VirtualThreadTaskOffloader` (`Executors.newVirtualThreadPerTaskExecutor()`) | `routing-handoff-service` | Prevents blocking Netty event-loop threads during PostgreSQL 16 I/O. |
| **Tail-Based OTel Sampling** | `TailSamplingSpanProcessor` + `ContextPropagatingExecutor` + `KafkaHeadersTracePropagator` | `shared-kernel` | Preserves 100% of error and slow (`> 100ms`) spans while sampling routine audio frames. |

---

## 9. ArchUnit & Quality Gate Enforcement Matrix

All pattern boundaries are mechanically enforced on every PR via `ArchitectureTest` (`make arch-check` / `make pre-pr`):

| Guardrail | Scope | Verification Mechanism |
| :--- | :--- | :--- |
| Domain Core Purity | `..domain..` in all modules | ArchUnit bans Spring, Netty, Kafka, Jackson, JPA, Lombok, and MapStruct imports. |
| Hexagonal Dependency Direction | `domain` vs `infrastructure` | ArchUnit forbids `domain` depending on `application` or `infrastructure`. |
| Port Naming Convention | `..domain.ports.inbound..` / `outbound..` | Inbound ports must end with `UseCase`; outbound ports must end with `Port`. |
| Zero Field Injection & Inline FQNs | `src/main/java` & `src/test/java` | ArchUnit bans `@Autowired` fields and inline fully qualified class names. |
| Top-Level Classes & 600-Line Ceiling | All production `.java` files | `make arch-check` fails if any production class exceeds 600 lines. |
