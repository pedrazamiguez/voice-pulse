# ─────────────────────────────────────────────────────────────────────────────
# VoicePulse — Developer Bootstrap & Quality Gates
# ─────────────────────────────────────────────────────────────────────────────

-include .env
-include .env.local
export SONAR_HOST_URL
export SONAR_TOKEN
export PATH := $(HOME)/.local/bin:$(PATH)

.PHONY: help setup hooks fast-check pre-pr test-web-audio check arch-check format test deps-check deps-update docker-infra docker-infra-down verify-infra docker-stack-build docker-stack docker-stack-down demo demo-down verify-demo lint-observability verify-stack verify-perf doctor clean ai-setup rag-index test-rag test-wiki test-changelog knowledge-update sonar roadmap-status load-smoke load-smoke-ci load-storm load-test load-soak load-ab-sampling load-capacity load-multinode

CYAN   := \033[0;36m
GREEN  := \033[0;32m
YELLOW := \033[1;33m
RED    := \033[0;31m
NC     := \033[0m

MVN    := ./mvnw

DEMO_MODE                      ?= local
DEMO_OBSERVABILITY             ?= false

LOAD_PROFILE                   ?= smoke
LOAD_HOST                      ?= localhost
LOAD_PORT                      ?= 8080
LOAD_TLS                       ?= false
LOAD_AWAIT_ECHO                ?= false
LOAD_FRAME_INTERVAL_MS         ?= 20
LOAD_CALLERS                   ?=
LOAD_RAMP_SECONDS              ?=
LOAD_CALL_DURATION_SECONDS     ?=
LOAD_SLO_MIN_SUCCESS_PERCENT   ?=
LOAD_SLO_MAX_FAILED            ?=
LOAD_SLO_P95_MS                ?=
LOAD_SLO_P99_MS                ?=
LOAD_SLO_MAX_MS                ?=

LOAD_JVM_ARGS = \
	-Dvoicepulse.load.gateway.host=$(LOAD_HOST) \
	-Dvoicepulse.load.gateway.port=$(LOAD_PORT) \
	-Dvoicepulse.load.gateway.tls=$(LOAD_TLS) \
	-Dvoicepulse.load.await-echo=$(LOAD_AWAIT_ECHO) \
	-Dvoicepulse.load.frame-interval-ms=$(LOAD_FRAME_INTERVAL_MS) \
	$(if $(LOAD_CALLERS),-Dvoicepulse.load.concurrent-callers=$(LOAD_CALLERS)) \
	$(if $(LOAD_RAMP_SECONDS),-Dvoicepulse.load.ramp-seconds=$(LOAD_RAMP_SECONDS)) \
	$(if $(LOAD_CALL_DURATION_SECONDS),-Dvoicepulse.load.call-duration-seconds=$(LOAD_CALL_DURATION_SECONDS)) \
	$(if $(LOAD_SLO_MIN_SUCCESS_PERCENT),-Dvoicepulse.load.slo.min-success-rate-percent=$(LOAD_SLO_MIN_SUCCESS_PERCENT)) \
	$(if $(LOAD_SLO_MAX_FAILED),-Dvoicepulse.load.slo.max-failed-requests=$(LOAD_SLO_MAX_FAILED)) \
	$(if $(LOAD_SLO_P95_MS),-Dvoicepulse.load.slo.p95-response-time-ms=$(LOAD_SLO_P95_MS)) \
	$(if $(LOAD_SLO_P99_MS),-Dvoicepulse.load.slo.p99-response-time-ms=$(LOAD_SLO_P99_MS)) \
	$(if $(LOAD_SLO_MAX_MS),-Dvoicepulse.load.slo.max-response-time-ms=$(LOAD_SLO_MAX_MS))

help: ## Display available targets
	@printf "\n$(CYAN)VoicePulse — Developer CLI$(NC)\n\n"
	@grep -h -E '^[a-zA-Z0-9_-]+:.*?## .*$$' $(MAKEFILE_LIST) | \
		awk 'BEGIN {FS = ":.*?## "}; {printf "  $(CYAN)%-20s$(NC) %s\n", $$1, $$2}'
	@printf "\n"

setup: hooks docker-infra ai-setup ## Full first-time developer bootstrap
	@printf "$(GREEN)✅ Setup complete. Ready to develop.$(NC)\n"

hooks: ## Install Git pre-commit and pre-push verification hooks
	@mkdir -p .git/hooks
	@cp scripts/pre-commit .git/hooks/pre-commit
	@chmod +x .git/hooks/pre-commit
	@cp scripts/pre-push .git/hooks/pre-push
	@chmod +x .git/hooks/pre-push
	@printf "$(GREEN)✅ Git pre-commit and pre-push hooks installed.$(NC)\n"

fast-check: ## Rapid incremental check (Spotless + ArchUnit, < 15s)
	@printf "$(YELLOW)⏳ Running fast quality gate (Spotless + ArchUnit)...$(NC)\n"
	@$(MVN) spotless:check test -Dtest=ArchitectureTest -q
	@printf "$(GREEN)✅ Fast check passed (< 15s).$(NC)\n"

test-web-audio: ## Run deterministic Node simulation tests for browser capture pipeline
	@printf "$(YELLOW)⏳ Running web audio capture pipeline tests...$(NC)\n"
	@node --test edge-gateway-service/src/test/js/
	@printf "$(GREEN)✅ Web audio capture pipeline tests passed.$(NC)\n"

pre-pr: arch-check test-web-audio ## Complete pre-PR gate (ArchUnit, 600-line audit, web audio tests, Spotless, SpotBugs)
	@printf "$(YELLOW)⏳ Running pre-PR static analysis & compiler audits...$(NC)\n"
	@$(MVN) spotless:check test-compile spotbugs:check -q
	@printf "$(GREEN)✅ Pre-PR verification passed (Spotless, SpotBugs, ArchUnit, 600-line ceiling).$(NC)\n"

check: arch-check ## Full cold check (clean, verify, spotbugs, jacoco, arch-check, sonar)
	@printf "$(YELLOW)⏳ Running full cold verification gate...$(NC)\n"
	@$(MVN) clean verify
	@if [ -n "$$SONAR_HOST_URL" ] && [ -n "$$SONAR_TOKEN" ]; then \
		$(MAKE) sonar; \
	fi
	@printf "$(GREEN)✅ Full quality check passed (Ready for PR).$(NC)\n"

arch-check: ## ArchUnit test suite & 600-line file ceiling audit
	@printf "$(YELLOW)⏳ Running ArchUnit tests & 600-line audit...$(NC)\n"
	@$(MVN) test -Dtest=ArchitectureTest
	@printf "$(YELLOW)Auditing Java file line counts (<= 600 lines)...$(NC)\n"
	@VIOLATIONS=$$(find . -type f -name "*.java" ! -path "*/test/*" ! -path "*/target/*" -exec wc -l {} + | awk '$$1 > 600 && $$2 != "total" {print $$0}'); \
	if [ -n "$$VIOLATIONS" ]; then \
		printf "$(RED)❌ 600-line ceiling violated:\n$$VIOLATIONS$(NC)\n"; \
		exit 1; \
	fi
	@printf "$(GREEN)✅ Architecture rules and file size ceiling verified.$(NC)\n"

format: ## Apply Spotless code formatting
	@printf "$(YELLOW)⏳ Applying Spotless code formatting...$(NC)\n"
	@$(MVN) spotless:apply -q
	@printf "$(GREEN)✅ Code formatting applied.$(NC)\n"

test: ## Run unit tests across all modules
	@printf "$(YELLOW)⏳ Running unit tests across all modules...$(NC)\n"
	@$(MVN) test -q
	@printf "$(GREEN)✅ Unit tests passed.$(NC)\n"

deps-check: ## Check for dependency and plugin updates
	@printf "$(YELLOW)⏳ Checking for available dependency updates...$(NC)\n"
	@$(MVN) versions:display-property-updates -DallowMajorUpdates=false
	@printf "$(GREEN)✅ Dependency update check complete.$(NC)\n"

deps-update: ## Update project dependency version properties to latest stable versions
	@printf "$(YELLOW)⏳ Updating dependency versions in pom.xml...$(NC)\n"
	@$(MVN) versions:update-properties -DallowMajorUpdates=false
	@$(MVN) spotless:apply -q
	@printf "$(GREEN)✅ Dependency versions updated and formatted.$(NC)\n"

docker-infra: ## Start local Kafka KRaft, Redis, and PostgreSQL
	@printf "$(YELLOW)⏳ Starting local Docker infrastructure...$(NC)\n"
	@docker compose -f docker-compose.infra.yml up -d
	@printf "$(GREEN)✅ Core infrastructure running in Docker.$(NC)\n"

docker-infra-down: ## Stop local Docker infrastructure
	@printf "$(YELLOW)⏳ Stopping local Docker infrastructure...$(NC)\n"
	@docker compose -f docker-compose.infra.yml down
	@printf "$(GREEN)✅ Infrastructure stopped.$(NC)\n"

verify-infra: ## Run end-to-end infrastructure health verification
	@./scripts/verify-infra.sh

docker-stack-build: ## Build all VoicePulse microservice container images
	@printf "$(YELLOW)⏳ Building VoicePulse microservice images...$(NC)\n"
	@docker compose build
	@printf "$(GREEN)✅ All service images built.$(NC)\n"

docker-stack: ## Start full VoicePulse stack with Prometheus, Grafana, and OTel Collector
	@printf "$(YELLOW)⏳ Starting full VoicePulse stack...$(NC)\n"
	@docker compose up -d --build
	@printf "$(GREEN)✅ Full VoicePulse stack running (Grafana: http://localhost:3000, Prometheus: http://localhost:9090).$(NC)\n"

docker-stack-down: ## Stop full VoicePulse stack
	@printf "$(YELLOW)⏳ Stopping full VoicePulse stack...$(NC)\n"
	@docker compose down
	@printf "$(GREEN)✅ Full VoicePulse stack stopped.$(NC)\n"

demo: ## Start turnkey local voice demo stack (DEMO_MODE=local|hybrid|mock|cloud, DEMO_OBSERVABILITY=false|true)
	@printf "$(YELLOW)⏳ Starting VoicePulse live demo stack (DEMO_MODE=$(DEMO_MODE), DEMO_OBSERVABILITY=$(DEMO_OBSERVABILITY))...$(NC)\n"
	@case "$(DEMO_OBSERVABILITY)" in \
		true|false) ;; \
		*) \
			printf "$(RED)❌ Invalid DEMO_OBSERVABILITY='$(DEMO_OBSERVABILITY)'. Expected true or false.$(NC)\n"; \
			exit 1 ;; \
	esac; \
	OBS_PROFILE=""; \
	OTEL_EXPORT="false"; \
	if [ "$(DEMO_OBSERVABILITY)" = "true" ]; then \
		OBS_PROFILE="observability"; \
		OTEL_EXPORT="true"; \
	fi; \
	case "$(DEMO_MODE)" in \
		local) \
			PROFILES="local-ai$${OBS_PROFILE:+,$${OBS_PROFILE}}"; \
			COMPOSE_PROFILES="$$PROFILES" STT_MODE=live TTS_MODE=live AI_MODE=live \
			OTEL_TRACING_EXPORT_ENABLED="$$OTEL_EXPORT" \
			docker compose -f docker-compose.demo.yml up -d --build ;; \
		hybrid) \
			PROFILES="hybrid$${OBS_PROFILE:+,$${OBS_PROFILE}}"; \
			COMPOSE_PROFILES="$$PROFILES" STT_MODE=live TTS_MODE=live AI_MODE=mock \
			OTEL_TRACING_EXPORT_ENABLED="$$OTEL_EXPORT" \
			docker compose -f docker-compose.demo.yml up -d --build ;; \
		mock) \
			COMPOSE_PROFILES="$$OBS_PROFILE" STT_MODE=mock TTS_MODE=mock AI_MODE=mock \
			OTEL_TRACING_EXPORT_ENABLED="$$OTEL_EXPORT" \
			docker compose -f docker-compose.demo.yml up -d --build ;; \
		cloud) \
			COMPOSE_PROFILES="$$OBS_PROFILE" STT_MODE=live TTS_MODE=live AI_MODE=live \
			OTEL_TRACING_EXPORT_ENABLED="$$OTEL_EXPORT" \
			docker compose -f docker-compose.demo.yml up -d --build ;; \
		*) \
			printf "$(RED)❌ Invalid DEMO_MODE='$(DEMO_MODE)'. Expected local, hybrid, mock, or cloud.$(NC)\n"; \
			exit 1 ;; \
	esac
	@printf "$(GREEN)✅ VoicePulse demo stack started (DEMO_MODE=$(DEMO_MODE), DEMO_OBSERVABILITY=$(DEMO_OBSERVABILITY)).$(NC)\n"
	@printf "   Caller Softphone: $(CYAN)http://localhost:8080/softphone/$(NC)\n"
	@printf "   Operator Console: $(CYAN)http://localhost:8082/console/$(NC)\n"
	@if [ "$(DEMO_OBSERVABILITY)" = "true" ]; then \
		printf "   Grafana:          $(CYAN)http://localhost:3000$(NC)\n"; \
		printf "   Prometheus:       $(CYAN)http://localhost:9090$(NC)\n"; \
	fi

demo-down: ## Stop turnkey local voice demo stack (including profiled AI and observability sidecars)
	@printf "$(YELLOW)⏳ Stopping VoicePulse demo stack...$(NC)\n"
	@docker compose -f docker-compose.demo.yml --profile local-ai --profile hybrid --profile observability down
	@printf "$(GREEN)✅ VoicePulse demo stack stopped.$(NC)\n"

verify-demo: ## Verify demo stack health, MCP servers, Spring services, and active AI/observability sidecars
	@DEMO_MODE="$(DEMO_MODE)" DEMO_OBSERVABILITY="$(DEMO_OBSERVABILITY)" ./scripts/verify-demo.sh

lint-observability: ## Validate Compose, Prometheus rules, OTel Collector, and Grafana configs
	@./scripts/lint-observability.sh

verify-stack: ## Verify health, Actuator metrics, Prometheus targets, and Grafana provisioning
	@./scripts/verify-stack.sh

verify-perf: ## Run performance hardening checks (PARANOID leak detection, VT pinning, and optional soak metrics)
	@./scripts/verify-perf-hardening.sh

doctor: ## Diagnose developer environment (Java 21, Maven Wrapper, Docker, uv, Git)
	@printf "\n$(CYAN)VoicePulse — Environment Diagnostics$(NC)\n"
	@printf "──────────────────────────────────────────────\n"
	@if command -v java >/dev/null 2>&1; then \
		printf "$(GREEN)✅ Java:          $$(java -version 2>&1 | head -n 1)$(NC)\n"; \
	else \
		printf "$(RED)❌ Java:          Missing (Java 21 required)$(NC)\n"; \
	fi
	@if [ -x ./mvnw ]; then \
		printf "$(GREEN)✅ Maven Wrapper: $$(./mvnw -version 2>&1 | head -n 1)$(NC)\n"; \
	elif command -v mvn >/dev/null 2>&1; then \
		printf "$(YELLOW)⚠️ Maven Wrapper: Missing (found system $$(mvn -version 2>&1 | head -n 1))$(NC)\n"; \
	else \
		printf "$(RED)❌ Maven Wrapper: Missing (./mvnw required)$(NC)\n"; \
	fi
	@if command -v docker >/dev/null 2>&1; then \
		printf "$(GREEN)✅ Docker:        $$(docker --version 2>&1)$(NC)\n"; \
	else \
		printf "$(RED)❌ Docker:        Missing$(NC)\n"; \
	fi
	@if command -v uv >/dev/null 2>&1; then \
		printf "$(GREEN)✅ uv:            $$(uv --version 2>&1)$(NC)\n"; \
	else \
		printf "$(RED)❌ uv:            Missing$(NC)\n"; \
	fi
	@if command -v git >/dev/null 2>&1; then \
		printf "$(GREEN)✅ Git:           $$(git --version 2>&1)$(NC)\n"; \
	else \
		printf "$(RED)❌ Git:           Missing$(NC)\n"; \
	fi
	@printf "──────────────────────────────────────────────\n\n"

clean: ## Clean build artifacts
	@printf "$(YELLOW)⏳ Cleaning build artifacts...$(NC)\n"
	@$(MVN) clean -q
	@printf "$(GREEN)✅ Build artifacts cleaned.$(NC)\n"

ai-setup: ## Bootstrap AI tooling, MCP servers, and local RAG
	@./scripts/ai-setup.sh

rag-index: ## Build or update local documentation vector database
	@printf "$(YELLOW)⏳ Indexing documentation with FastEmbed CPU ONNX...$(NC)\n"
	@uv run scripts/rag_indexer.py
	@printf "$(GREEN)✅ Documentation RAG index up to date.$(NC)\n"

test-rag: ## Run RAG unit and integration tests
	@printf "$(YELLOW)⏳ Running RAG verification test suite...$(NC)\n"
	@uv run scripts/test_rag.py
	@printf "$(GREEN)✅ RAG tests passed.$(NC)\n"

test-wiki: ## Run GitHub Wiki sync unit and smoke tests
	@printf "$(YELLOW)⏳ Running Wiki sync test suite...$(NC)\n"
	@python3 -m unittest scripts/test_sync_wiki.py -v
	@printf "$(GREEN)✅ Wiki sync tests passed.$(NC)\n"

test-changelog: ## Run Node.js changelog and release automation unit tests
	@printf "$(YELLOW)⏳ Running changelog & release automation test suite...$(NC)\n"
	@node --test .github/scripts/*.test.js .github/scripts/__tests__/*.test.js
	@printf "$(GREEN)✅ Changelog & release automation tests passed.$(NC)\n"

knowledge-update: ## Refresh all AI indexes (voicepulse-rag, graphify, codebase-memory)
	@printf "$(YELLOW)⏳ Refreshing AI code graphs and RAG databases...$(NC)\n"
	@uv run scripts/rag_indexer.py
	@graphify update . 2>/dev/null || true
	@codebase-memory-mcp cli index_repository "{\"repo_path\": \"$$(pwd)\"}" 2>/dev/null || true
	@printf "$(GREEN)✅ All AI knowledge graphs up to date.$(NC)\n"

sonar: ## Run SonarQube analysis locally (uses .env.local or SONAR_HOST_URL & SONAR_TOKEN)
	@printf "$(YELLOW)⏳ Running SonarQube static analysis and quality gate...$(NC)\n"
	@if [ -z "$$SONAR_HOST_URL" ]; then \
		printf "$(RED)❌ SONAR_HOST_URL is not set. Set SONAR_HOST_URL in .env.local or export SONAR_HOST_URL=...$(NC)\n"; \
		exit 1; \
	fi
	@if [ -z "$$SONAR_TOKEN" ]; then \
		printf "$(RED)❌ SONAR_TOKEN is not set. Set SONAR_TOKEN in .env.local or export SONAR_TOKEN=...$(NC)\n"; \
		exit 1; \
	fi
	@$(MVN) clean verify org.sonarsource.scanner.maven:sonar-maven-plugin:sonar \
		-Dsonar.host.url="$$SONAR_HOST_URL" \
		-Dsonar.token="$$SONAR_TOKEN" \
		-Dsonar.qualitygate.wait=true \
		-Dsonar.qualitygate.timeout=300
	@printf "$(GREEN)✅ SonarQube analysis completed and Quality Gate passed.$(NC)\n"

roadmap-status: ## Display executive progress briefing, platform capabilities & test guidance
	@./scripts/roadmap-status.sh

load-smoke: ## Run Gatling WebSocket smoke load gate against running stack
	@printf "$(YELLOW)⏳ Running Gatling smoke load gate against $(LOAD_HOST):$(LOAD_PORT)...$(NC)\n"
	@LOAD_HOST="$(LOAD_HOST)" LOAD_PORT="$(LOAD_PORT)" LOAD_TLS="$(LOAD_TLS)" \
		LOAD_PROFILE="$(LOAD_PROFILE)" LOAD_AWAIT_ECHO="$(LOAD_AWAIT_ECHO)" \
		LOAD_FRAME_INTERVAL_MS="$(LOAD_FRAME_INTERVAL_MS)" \
		LOAD_CALLERS="$(LOAD_CALLERS)" LOAD_RAMP_SECONDS="$(LOAD_RAMP_SECONDS)" \
		LOAD_CALL_DURATION_SECONDS="$(LOAD_CALL_DURATION_SECONDS)" \
		LOAD_SLO_MIN_SUCCESS_PERCENT="$(LOAD_SLO_MIN_SUCCESS_PERCENT)" \
		LOAD_SLO_MAX_FAILED="$(LOAD_SLO_MAX_FAILED)" \
		LOAD_SLO_P95_MS="$(LOAD_SLO_P95_MS)" LOAD_SLO_P99_MS="$(LOAD_SLO_P99_MS)" \
		LOAD_SLO_MAX_MS="$(LOAD_SLO_MAX_MS)" \
		./scripts/load-smoke-gate.sh
	@printf "$(GREEN)✅ Gatling smoke load gate passed.$(NC)\n"

load-smoke-ci: ## Run self-contained loopback Gatling smoke gate with PARANOID leak check
	@printf "$(YELLOW)⏳ Running self-contained CI load smoke gate on port $(LOAD_PORT)...$(NC)\n"
	@LOAD_HOST="$(LOAD_HOST)" LOAD_PORT="$(LOAD_PORT)" LOAD_TLS="$(LOAD_TLS)" \
		LOAD_PROFILE="$(LOAD_PROFILE)" LOAD_FRAME_INTERVAL_MS="$(LOAD_FRAME_INTERVAL_MS)" \
		./scripts/load-smoke-gate.sh --self-contained
	@printf "$(GREEN)✅ Self-contained CI load smoke gate passed.$(NC)\n"

load-storm: ## Run Gatling WebSocket 10,000-call storm-surge load test
	@printf "$(YELLOW)⏳ Running Gatling 10,000-call storm-surge simulation against $(LOAD_HOST):$(LOAD_PORT)...$(NC)\n"
	@$(MVN) -pl load-generator test-compile gatling:test \
		-Dvoicepulse.load.profile=storm_surge $(LOAD_JVM_ARGS)
	@printf "$(GREEN)✅ Gatling storm-surge simulation passed.$(NC)\n"

load-test: ## Run configurable Gatling load test (LOAD_PROFILE=$(LOAD_PROFILE))
	@printf "$(YELLOW)⏳ Running Gatling load simulation (profile=$(LOAD_PROFILE)) against $(LOAD_HOST):$(LOAD_PORT)...$(NC)\n"
	@$(MVN) -pl load-generator test-compile gatling:test \
		-Dvoicepulse.load.profile=$(LOAD_PROFILE) $(LOAD_JVM_ARGS)
	@printf "$(GREEN)✅ Gatling load simulation passed.$(NC)\n"

load-soak: ## Run sustained 100-caller soak benchmark with memory & queue depth sampling
	@./scripts/load-soak-monitor.sh

load-ab-sampling: ## Run 200-caller OTel sampling A/B comparison (1.0 vs 0.10 vs 0.05)
	@./scripts/load-ab-sampling.sh

load-capacity: ## Run host tuning pre-flight and SIMPLE-mode capacity Gatling test
	@./scripts/load-capacity-preflight.sh
	@$(MAKE) load-test LOAD_PROFILE=$(LOAD_PROFILE)

load-multinode: ## Run staged multi-node (1k -> 5k -> 10k) benchmark against docker-compose.multinode.yml
	@./scripts/load-multinode-staged.sh

