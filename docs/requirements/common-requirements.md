# Common Engineering Requirements Analysis (C1–C12)

This document analyzes all cross-cutting engineering, operational, verification, and documentation requirements (`C1`–`C12`) and defines how MeterFlow satisfies each within the project constraints (Spring Boot 4.x, Java 21, 8 GB RAM local Docker Compose, zero paid cloud dependencies).

---

## C1 — Technology Stack and One-Command Docker Compose Startup
- **Requirement**: Adhere strictly to the baseline technology stack (Java 21 LTS, Spring Boot 4.x, Spring Modulith, Spring Batch, PostgreSQL, Flyway, Redis, Thymeleaf/Chart.js, Maven, Docker Compose) and start the complete system with one command (`docker compose up --build` or `docker compose up -d`).
- **Design Approach**:
  - Multi-stage `Dockerfile` (Maven build stage with dependency caching -> Eclipse Temurin 21 JRE runtime image with non-root user and JVM memory flags `-XX:MaxRAMPercentage=75.0` or explicit `-Xms512m -Xmx1280m`).
  - `compose.yaml` defines 3 core services (`meterflow-app`, `postgres`, `redis`) with explicit `mem_limit` caps totaling ~3.3 GB so the full stack plus OS/IDE fits cleanly within an **8 GB RAM laptop**.
  - PostgreSQL and Redis declare Docker `healthcheck` probes; `meterflow-app` uses `depends_on: condition: service_healthy`. Flyway runs automatically on startup.
  - Exact dependency versions for Spring Boot 4.x, Spring Modulith 2.x, Spring Batch 6.x, and Testcontainers are **flagged for Phase 1 verification** against Maven Central / Spring Initializr.

## C2 — Profiles, Environment Variables, Typed Configuration, Validation & Secret Management
- **Requirement**: Externalized configuration across environments (`local`, `docker`, `test`, `ci`), strongly typed config properties with startup validation, and zero committed plaintext secrets.
- **Design Approach**:
  - Profiles: `application.yaml` (shared defaults), `application-local.yaml` (local host Postgres/Redis), `application-docker.yaml` (Docker DNS names), `application-test.yaml` (Testcontainers dynamic properties).
  - Typed `@ConfigurationProperties` records annotated with `@Validated` and Jakarta Bean Validation (`@NotBlank`, `@Min`, `@Max`, `@Positive`), e.g., `MeterFlowIngestionProperties`, `MeterFlowBillingProperties`, `MeterFlowDunningProperties`, `MeterFlowWebhookProperties`, `MeterFlowSecurityProperties`. Application fails fast on startup if required configuration or signing secrets are missing/invalid.
  - `.env.example` documents every environment variable with safe dev defaults; `.env` is strictly `.gitignore`d. Webhook endpoint signing secrets are encrypted at rest in PostgreSQL using an application-configured symmetric key (`METERFLOW_CRYPTO_KEY`) injected via environment variable.

## C3 — OpenAPI, Spring Security, Bean Validation, RFC 9457 Errors & Pagination
- **Requirement**: Machine-readable OpenAPI 3.1 specification, Spring Security RBAC + customer isolation, Jakarta Bean Validation, RFC 9457 Problem Details error responses, and standardized pagination.
- **Design Approach**:
  - `springdoc-openapi-starter-webmvc-ui` (verify Spring Boot 4.x compatible version in Phase 1) exposes `/v3/api-docs` and `/swagger-ui.html`.
  - Global `@RestControllerAdvice` produces RFC 9457 `ProblemDetail` payloads (`application/problem+json`) with stable `type` URIs, `errorCode`, `correlationId`, and structured `errors[]` field validation details.
  - Uniform `page` (0-based), `size` (max 100), `sort` query convention for administrative endpoints, plus cursor/keyset support (`afterTimestamp`, `afterId`) for high-volume usage event queries.

## C4 — Actuator, Health, Readiness, Micrometer, Tracing & Structured JSON Logs
- **Requirement**: Production-grade observability out of the box without paid SaaS APM services.
- **Design Approach**:
  - Spring Actuator exposes `/actuator/health/liveness`, `/actuator/health/readiness` (checking PostgreSQL, Redis, and outbox worker heartbeat), `/actuator/info`, and `/actuator/prometheus` (restricted to `ADMIN` / internal Docker network).
  - Micrometer custom metrics: `meterflow.ingestion.events.accepted`, `meterflow.ingestion.events.duplicate`, `meterflow.ingestion.events.rejected`, `meterflow.outbox.lag.seconds`, `meterflow.outbox.backlog.count`, `meterflow.billing.run.duration`, `meterflow.billing.invoices.finalized`, `meterflow.webhook.deliveries.outcome`.
  - Micrometer Tracing (OpenTelemetry / Brave bridge — verify Boot 4.x starter in Phase 1) propagates `traceId` and `spanId` across HTTP threads, outbox records (`correlation_id`), and Spring Batch partitions.
  - Logback JSON encoder (`logstash-logback-encoder` or Spring Boot structured logging `logging.structured.format.console=logstash`) outputs structured JSON logs containing `timestamp`, `level`, `traceId`, `module`, `customerId` (masked/non-PII), and `message` — zero sensitive secrets/tokens logged.

## C5 — Unit Tests, Slice Tests, Testcontainers, Quality Scripts & CI
- **Requirement**: Comprehensive automated test pyramid, real database/cache integration via Testcontainers, runnable verification scripts, and GitHub Actions CI.
- **Design Approach**:
  - **Unit tests** (`*Test.java`): Pure domain tests for `Money`, `ChargeCalculator` strategies, proration math, subscription state transitions, and webhook HMAC signing (no Spring context).
  - **Slice tests**: `@WebMvcTest` for controller validation/RFC 9457/RBAC, `@DataJpaTest` for repository queries & uniqueness constraints.
  - **Integration tests** (`*IT.java`): Testcontainers (`PostgreSQLContainer`, Redis container) verifying Flyway migrations, concurrent idempotent ingestion, Spring Batch restartability, and dunning transitions.
  - **Quality scripts** (`scripts/`): `verify-all.sh`, `run-load-test.sh` (k6), `run-accuracy-test.sh` (1M events + independent reference comparator).
  - **GitHub Actions** (`.github/workflows/ci.yml`): compiles, runs unit/slice/Modulith tests, runs Testcontainers ITs, checks formatting/Checkstyle/Spotless (if configured), and uploads test reports.

## C6 — Architecture Verification Tests
- **Requirement**: Programmatic enforcement of module boundaries, dependency direction, and architectural rules in CI.
- **Design Approach**:
  - `ModularityTests` executing `ApplicationModules.of(MeterFlowApplication.class).verify()` to detect forbidden cross-module internal accesses or circular dependencies at build time.
  - **ArchUnit rules** enforcing:
    - No circular package dependencies.
    - Controllers live only in `*.api` (or `*.api.web`), never access `*Repository` directly (must go through `*.application`).
    - Domain packages (`*.domain`) remain free of Spring Web / JPA controller annotations and must not use `double`/`float` for monetary fields.
    - `shared` module has zero outbound dependencies on any business module.

## C7 — C4 Diagrams, ADRs, Utility Tree & Mini-ATAM
- **Requirement**: Rigorous architectural documentation rooted in engineering trade-offs.
- **Design Approach**: Completed in Phase 0 under `docs/architecture/`, `docs/adr/`, and `docs/quality/`, maintained continuously as code evolves through Phases 1–14.

## C8 — Pattern Justification
- **Requirement**: Every GoF/enterprise pattern used must solve an explicit functional or quality requirement — no speculative over-engineering.
- **Design Approach**: Documented in [Pattern Justification Matrix](../patterns/pattern-justification.md), covering Strategy, Composite, Visitor, State, Template Method, Builder, and Observer.

## C9 — Quality Evidence Report
- **Requirement**: Empirical proof (not estimates) produced after implementation that QA1–QA5 meet targets.
- **Design Approach**: In Phase 13, automated test harnesses produce a `docs/quality/quality-evidence-report.md` artifact containing raw k6 outputs, 1M-event reconciliation logs, 10k-customer batch job durations + crash-restart logs, and QA4/QA5 test results.

## C10 — Instructor Checkpoint Change Request
- **Requirement**: Demonstrate architectural agility by accommodating an unseen instructor change request (such as a new charge type or metric variant) cleanly.
- **Design Approach**: Driven directly by QA4's `ChargeCalculator` SPI + `ChargeCalculatorRegistry` + `MetricFilter` dynamic evaluation, minimizing touched files and preserving existing calculator tests untouched.

## C11 — Incremental Git History & AI Usage Log
- **Requirement**: Clean atomic commits mapped to phases/features and transparent logging of AI-assisted engineering decisions and verification.
- **Design Approach**: Phase-aligned Git branch/commit workflow (`feat(phase-X): ...`, `docs(phase-0): ...`) plus a maintained `docs/planning/ai-usage-log.md` (created from Phase 1 onward or tracked per phase) recording prompt scope, generated artifacts, and human verification outcomes.

## C12 — Fifteen-Minute Live Technical Defence
- **Requirement**: Clear, defensible live demonstration and architectural Q&A covering end-to-end flows, database invariants, failure recovery, and quality measurements.
- **Design Approach**: Phase 14 creates demo runbooks, live failure-injection scripts (crashing Spring Batch mid-run and restarting cleanly), and a concise executive architecture walkthrough aligned 1:1 with `docs/`.
