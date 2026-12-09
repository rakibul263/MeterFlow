# MeterFlow Implementation Roadmap (Phases 0–14)

This roadmap defines the incremental delivery plan from Phase 0 architecture through Phase 14 technical defence. **No implementation phases are started during Phase 0.**

---

## Phase Dependency Overview

```text
Phase 0 (Architecture) -> Phase 1 (Skeleton & Infra) -> Phase 2 (Identity & Customer)
  -> Phase 3 (Metrics & Ingestion) -> Phase 4 (Aggregation & Late Events)
  -> Phase 5 (Pricing Engine) -> Phase 6 (Subscriptions) -> Phase 7 (Billing Engine)
  -> Phase 8 (Credits & Corrections) -> Phase 9 (Live Spend) -> Phase 10 (Payments & Dunning)
  -> Phase 11 (Webhooks & Simulation) -> Phase 12 (Admin & Customer UI)
  -> Phase 13 (Performance & Quality Evidence) -> Phase 14 (Docs & Defence)
```

---

## Detailed Phase Breakdown

### Phase 0 — Architecture and Planning
- **Objective**: Establish complete requirements analysis, module boundaries, C4/ERD/sequence diagrams, database design, API contracts, security threat model, ADRs, risk register, and roadmap.
- **Requirements Covered**: C7, partial C8, Foundation for FR1–FR10, QA1–QA5, C1–C12.
- **Prerequisites**: Project specification.
- **Main Tasks**: Author all 35 files under `docs/` covering requirements, architecture, DB, API, ADRs, patterns, quality, security, planning, and open technical questions.
- **Deliverables**: Complete `docs/` directory and Phase 0 Acceptance Checklist.
- **Dependencies**: None.
- **Acceptance Criteria**: All checkboxes in `phase-0-acceptance-criteria.md` satisfied; zero contradictions across diagrams and schemas.
- **Testing Requirements**: Manual consistency audit and Mermaid syntax validation.

---

### Phase 1 — Project Initialization and Infrastructure
- **Objective**: Bootstrap Maven multi-module-package Spring Boot 4.x skeleton, Flyway baseline, Docker Compose 8 GB topology, observability, RFC 9457 error framework, `shared` primitives (`Money`, `ClockProvider`, `OutboxEvent`), and CI pipeline.
- **Requirements Covered**: C1, C2, C3 (partial: RFC 9457/OpenAPI/pagination), C4, C5 (skeleton/CI), C6, ADR-001, ADR-004.
- **Prerequisites**: Phase 0 approved; verify Spring Boot 4.x / Spring Modulith / Spring Batch / Spring Retry / Testcontainers exact coordinates in Maven Central.
- **Main Implementation Tasks**: Create `pom.xml`, `Dockerfile`, `compose.yaml` (`8 GB` limits), `.env.example`, `.github/workflows/ci.yml`, `application*.yaml`, typed `@ConfigurationProperties` (`@Validated`), Flyway `V1` infra tables (`outbox_events`, `audit_logs`, `event_publication`), `Money` + `CurrencyCode`, `ProblemDetailAdvice`, `ModularityTests` + ArchUnit.
- **Deliverables**: Running `docker compose up --build` exposing `/actuator/health/readiness`, `/v3/api-docs`, and structured JSON logs.
- **Dependencies**: Phase 0.
- **Acceptance Criteria**: One-command Docker startup succeeds; `ModularityTests` & `MoneyTest` pass in CI; startup fails cleanly when required secrets are missing.
- **Testing Requirements**: Unit tests (`Money`, `HALF_EVEN`, currency mismatch), Spring Modulith `verify()`, ArchUnit checks, Smoke IT via Testcontainers.

---

### Phase 2 — Identity and Customer Management
- **Objective**: Implement RBAC authentication (JWT + scoped API keys + password hashing), tenant-isolated `CustomerUser` mapping, `Customer`, billing/tax profiles, and customer budgets.
- **Requirements Covered**: C3 (Spring Security), FR7 (budget CRUD), Security controls (`THR-01`, `THR-02`, `THR-06`).
- **Prerequisites**: Phase 1.
- **Main Implementation Tasks**: Flyway `V2` identity & customer tables; `identity` security filter chain, BCrypt hashing, `/auth/*`, `/users`, `/api-keys`; `customer` CRUD, `CustomerLookupApi`, `CustomerBudget` endpoints, `TenantAuthorizationGuard`, Redis customer read-through lookup.
- **Deliverables**: Secured `/api/v1/auth/**`, `/api/v1/customers/**`, and `/api/v1/customers/{id}/budgets` endpoints.
- **Dependencies**: Phase 1.
- **Acceptance Criteria**: All 4 roles enforce matrix rules; Customer A receives `403`/`404` accessing Customer B; API keys store only SHA-256 hashes.
- **Testing Requirements**: `@WebMvcTest` RBAC/IDOR security matrix tests, `@DataJpaTest` unique checks, Testcontainers auth/customer ITs.

---

### Phase 3 — Metric Catalogue and Event Ingestion
- **Objective**: Implement configurable `MetricDefinition`/`MetricFilter` CRUD and high-throughput batched event ingestion (`<= 1,000` events/request) with `(customer_id, idempotency_key)` deduplication and chunked `OutboxEvent` persistence.
- **Requirements Covered**: FR1 (ingestion/idempotency/partial acceptance), FR2 (metric catalogue), QA2 (hot write path), ADR-002, ADR-003.
- **Prerequisites**: Phase 2.
- **Main Implementation Tasks**: Flyway `V3` metering tables (`metric_definitions`, `metric_filters`, `usage_events`, `idempotency_records`); `MetricCatalogueController`; `JdbcBatchUsageRepository` using `ON CONFLICT DO NOTHING RETURNING`; canonical SHA-256 `payload_hash` check; `202`/`207` batch response builder; Redis rate limiting.
- **Deliverables**: `POST /api/v1/usage-events/batch`, `/api/v1/metrics`, keyset-paginated `GET /api/v1/customers/{id}/usage-events`.
- **Dependencies**: Phase 2.
- **Acceptance Criteria**: Concurrent duplicate requests produce exact 1 row and 1 outbox entry; conflicting payload hash returns `IDEMPOTENCY_CONFLICT` without failing valid siblings; batch > 1,000 rejects `400`.
- **Testing Requirements**: Unit tests (payload hash & item validation), Multi-threaded Testcontainers concurrency duplicate IT, `@WebMvcTest` partial-acceptance tests.

---

### Phase 4 — Aggregation Engine & Late-Event Classification
- **Objective**: Implement `OutboxUsageProcessor` async workers, dynamic `MetricFilter` evaluation, all 5 aggregation types (`SUM`, `COUNT`, `MAXIMUM`, `UNIQUE_COUNT`, `LATEST_VALUE`), and `72-hour` grace window late-event classification.
- **Requirements Covered**: FR1 (async + late events + `>72h` exclusion), FR2 (dynamic filters + 5 aggregations), QA1 (exact `UNIQUE_COUNT`), ADR-003.
- **Prerequisites**: Phase 3.
- **Main Implementation Tasks**: Flyway `V4` (`usage_aggregations`, `usage_aggregation_distinct_values`, `usage_adjustments`, period window projection); `FOR UPDATE SKIP LOCKED` outbox consumer; `DynamicMetricFilterEvaluator`; monotonic `LATEST_VALUE`; `LateEventClassifier` (`<= 72h` -> `UsageAdjustment`, `> 72h` -> `EXPIRED_BEYOND_GRACE`); dead-letter handling after 5 retries; emit `UsageAggregatedEvent`.
- **Deliverables**: Working async pipeline turning raw `usage_events` into `usage_aggregations` and `usage_adjustments`.
- **Dependencies**: Phase 3.
- **Acceptance Criteria**: Out-of-order events, worker restarts, and dynamic filter changes produce exact deterministic aggregations without editing aggregation code.
- **Testing Requirements**: Unit tests for every filter operator & aggregation type; Testcontainers crash-retry idempotency IT; exact `72h` boundary clock-travel IT.

---

### Phase 5 — Pricing Engine
- **Objective**: Implement `catalogue` plan versioning, immutable publish guard, regional `TaxRule`s, and the extensible Strategy + Template + Composite + Visitor + Registry `PricingEngine`.
- **Requirements Covered**: FR3 (all 6 charge types, allowances, commitments, `BDT`/`USD`), FR10 (immutable versions), QA4 (Open/Closed extensibility), ADR-004.
- **Prerequisites**: Phase 1 (`Money`).
- **Main Implementation Tasks**: Flyway `V5` catalogue & tax tables; `PricingPlan`/`PricingPlanVersion` immutability enforcement; `AbstractChargeCalculator` + 6 built-in calculators (`FLAT_FEE`, `PER_UNIT`, `GRADUATED_TIER`, `VOLUME_TIER`, `PACKAGE`, `PER_SEAT`); `ChargeCalculatorRegistry`; `PricingComponent` composite; `ChargeExplanationVisitor`.
- **Deliverables**: Plan/Version/Tax REST APIs and `PricingEngineApi`.
- **Dependencies**: Phase 1, Phase 2.
- **Acceptance Criteria**: Editing `PUBLISHED` plan version returns `409`; synthetic test calculator registers via Spring DI with `0` lines changed in existing calculators; currency mismatch throws `422`.
- **Testing Requirements**: Exhaustive tier/package/commitment unit tests; Open/Closed plugin integration test (`QA4`).

---

### Phase 6 — Subscription Management
- **Objective**: Implement subscription state machine (`TRIALING`..`EXPIRED`), immediate & end-of-period upgrades/downgrades, `DECIMAL128` proration, pause/resume/cancel, trial lifecycle, and immutable `SubscriptionHistory`.
- **Requirements Covered**: FR4, FR10 (migration), QA4/ADR-004 (proration precision).
- **Prerequisites**: Phase 4 (`MeteringPeriodWindowApi`), Phase 5 (`catalogue`).
- **Main Implementation Tasks**: Flyway `V6` subscription & trial tables; `SubscriptionStateMachine`; `ProrationCalculator`; `PeriodRolloverScheduler` (EOP changes, trial conversion/expiration); `SubscriptionHistory` append-only audit; `POST /subscriptions/**` APIs.
- **Deliverables**: Complete subscription lifecycle & proration subsystem syncing period windows to `metering`.
- **Dependencies**: Phase 4, Phase 5.
- **Acceptance Criteria**: Invalid state transitions return `409`; concurrent upgrade/cancel resolves cleanly via `@Version`; proration credits/charges reconcile to exact paisa/cent.
- **Testing Requirements**: Full state-transition matrix unit tests; proration edge unit tests; Testcontainers EOP rollover & concurrency ITs.

---

### Phase 7 — Billing Engine (Spring Batch)
- **Objective**: Build restartable, customer-partitioned Spring Batch billing runs generating draft/finalized immutable invoices, tax calculation, line event traceability, and 1-call explanation endpoints.
- **Requirements Covered**: FR5, QA3, QA5 (1-call explain), ADR-005.
- **Prerequisites**: Phase 4 (`usage_aggregations`/`usage_adjustments`), Phase 5 (`PricingEngine`, `TaxRule`), Phase 6 (`Subscription`, proration).
- **Main Implementation Tasks**: Flyway `V7` invoicing & Spring Batch `BATCH_*` tables + partial unique indexes (`uq_finalized_periodic_invoice`); `PrepareBillingRunTasklet`; `CustomerRangePartitioner`; `InvoiceGenerationProcessor` (integrates `PricingEngine`, pending `UsageAdjustment`s, `SubscriptionChange` prorations, `TaxRule`s); `InvoicePersistenceWriter` + `InvoiceFinalizedEvent`; `GET /invoices/{id}/explain`.
- **Deliverables**: `/api/v1/billing-runs/**` and `/api/v1/invoices/**` endpoints with immutable `FINALIZED` guard.
- **Dependencies**: Phase 6.
- **Acceptance Criteria**: Restarting after simulated mid-batch crash yields `0` duplicate invoices; single bad customer fails cleanly in `billing_run_customers` without failing healthy peers; 1 API call explains every invoice line.
- **Testing Requirements**: Spring Batch crash-restart Testcontainers IT; skip-isolation IT; immutable invoice mutation `409` IT.

---

### Phase 8 — Credits and Corrections
- **Objective**: Implement prepaid `CreditAccount`/`CreditTransaction` double-entry-style ledger, atomic invoice credit deduction, immutable `CreditNote`s, and post-finalization `InvoiceAdjustment`s.
- **Requirements Covered**: FR5 (credit application), FR6, QA1 (ledger invariants).
- **Prerequisites**: Phase 7 (`invoices`).
- **Main Implementation Tasks**: Flyway `V8` `credit_accounts` + `credit_transactions`; `CreditLedgerService` (`CreditApplicationApi` wired into Phase 7 `InvoicePersistenceWriter`); `CreditNoteService` (emits `CreditNoteIssuedEvent` -> grants credit); `InvoiceAdjustment` workflows; `/credits` and `/credit-notes` endpoints.
- **Deliverables**: Auditable credit ledger and dispute correction workflows.
- **Dependencies**: Phase 7.
- **Acceptance Criteria**: `SUM(transactions) == balance_amount`; double invoice credit application blocked by `uq_credit_tx_invoice_operation`; over-refunding above `invoice.grossTotalAmount` returns `422`.
- **Testing Requirements**: Parallel credit debit race Testcontainers IT; credit note over-limit validation tests.

---

### Phase 9 — Live Spend and Customer Portal APIs
- **Objective**: Implement event-driven Redis `LiveSpend` calculation using shared `PricingEngine` logic, `<= 1 minute` refresh, PostgreSQL fallback, and deduplicated `50%` / `80%` / `100%` budget alerts.
- **Requirements Covered**: FR7, QA5 (`<= 1%` parity), ADR-006.
- **Prerequisites**: Phase 4 (`UsageAggregatedEvent`), Phase 7 (`invoicing`).
- **Main Implementation Tasks**: Flyway `V9` `budget_threshold_alerts`; `LiveSpendListener` & `LiveSpendService`; Redis serialization (`TTL=120s`); budget threshold checker emitting `UsageThresholdReachedEvent`; `notification` module event listener & deduplication (`V9` notification tables); `GET /customers/{id}/live-spend`.
- **Deliverables**: Sub-minute live spend API & budget alerting pipeline.
- **Dependencies**: Phase 7 (or parallel after Phase 6/7).
- **Acceptance Criteria**: Redis flush falls back seamlessly to PostgreSQL; alerts emit exactly once per threshold per period across restarts; live estimate matches closed invoice within `<= 1%`.
- **Testing Requirements**: Testcontainers Redis+PG freshness & cache-flush IT; threshold dedup IT; estimate-vs-invoice parity test.

---

### Phase 10 — Payments and Dunning
- **Objective**: Implement `MockPaymentProvider`, `Payment`/`PaymentAttempt` tracking on finalized invoices, persistent Day 1 / Day 3 / Day 7 `DunningRecord`/`PaymentRetry` scheduler, `ACTIVE -> PAST_DUE -> SUSPENDED` lifecycle, and reactivation on recovery.
- **Requirements Covered**: FR8.
- **Prerequisites**: Phase 8 (`payments` module baseline & `invoicing`).
- **Main Implementation Tasks**: Flyway `V10` `payments`, `payment_attempts`, `dunning_records`, `payment_retries`; `MockPaymentProvider`; `FinalizedInvoicePaymentListener`; `DunningRetryScheduler` (`FOR UPDATE SKIP LOCKED`); `DunningEscalatedEvent` & `PaymentSucceededEvent` wiring to `subscription` & `customer` status reactivation.
- **Deliverables**: Automated payment collection, persistent dunning retry engine, and manual pay endpoint.
- **Dependencies**: Phase 8, Phase 9.
- **Acceptance Criteria**: Deterministic `ClockProvider` time-travel IT verifies Day 1, Day 3, Day 7 sequence, `SUSPENDED` after Day 7, and instant reactivation upon manual or retry payment success.
- **Testing Requirements**: Time-travel dunning state machine Testcontainers IT; mock decline/recovery ITs.

---

### Phase 11 — Webhooks and Pricing Simulation
- **Objective**: Implement HMAC-SHA256 signed webhook delivery (`invoice.finalised`, `payment.failed`, `usage.threshold_reached`) with exponential backoff, SSRF checks, manual replay, and read-only historical `simulation` plan comparison.
- **Requirements Covered**: FR9, FR10 (historical simulation & comparison).
- **Prerequisites**: Phase 7, Phase 9, Phase 10.
- **Main Implementation Tasks**: Flyway `V11` `webhook_*` tables; AES-256-GCM secret encryption; SSRF IP validator; `HmacSha256Signer`; non-blocking `WebhookDeliveryWorker`; manual replay endpoint; `simulation` `HistoricalSimulationService` & `PlanComparisonService` (`POST /api/v1/simulations/plan-comparison`).
- **Deliverables**: Reliable webhook dispatcher + dry-run plan comparison API.
- **Dependencies**: Phase 10.
- **Acceptance Criteria**: Webhook HTTP calls hold 0 DB connections; HMAC signature validates against raw payload + timestamp; replay adds attempt without duplicating `WebhookDelivery`; simulation causes 0 DB mutations.
- **Testing Requirements**: WireMock `503`/timeout backoff & replay IT; HMAC signature verification test; SSRF unit tests; simulation zero-mutation IT.

---

### Phase 12 — Admin and Customer UI
- **Objective**: Build responsive server-rendered Thymeleaf + Bootstrap/custom CSS + Chart.js web console for Administrators, Billing Operators, and Customers.
- **Requirements Covered**: Frontend baseline, C3 (UI CSRF/session), FR7, FR5, FR9, FR10 visibility.
- **Prerequisites**: Phase 11.
- **Main Implementation Tasks**: Stateful session + CSRF security config for `/ui/**`; Admin views (Customers, Metric Builder, Pricing Plan Version Studio, Billing Runs, Dunning Monitor, Simulation Tool); Customer Portal views (Chart.js Live Spend & Usage Charts, Budget Config, Interactive Invoice Explanation modal, Credit Ledger, Pay Now, Webhook Logs/Replay).
- **Deliverables**: Complete `/ui/**` Thymeleaf templates and static JS/CSS assets.
- **Dependencies**: Phase 11.
- **Acceptance Criteria**: Every workflow works end-to-end via browser UI; XSS escaping & CSRF tokens verified; customer portal respects strict tenant isolation.
- **Testing Requirements**: `@WebMvcTest` UI security/CSRF tests + end-to-end smoke navigation tests.

---

### Phase 13 — Performance and Quality Verification
- **Objective**: Execute all quantitative benchmarks (`QA1`–`QA5`), tune provisional batch/outbox parameters inside the 8 GB Docker Compose envelope, accommodate instructor checkpoint (`C10`), and publish the empirical **Quality Evidence Report** (`C9`).
- **Requirements Covered**: QA1, QA2, QA3, QA4, QA5, C9, C10.
- **Prerequisites**: Phase 12.
- **Main Implementation Tasks**: Implement independent reference calculator + 1M-event QA1 harness (`scripts/run-accuracy-test.sh`); k6 `2,000 EPS` load scripts (`scripts/run-load-test.sh`); 10k-customer QA3 sweep & crash-restart harness; QA4 extension check; QA5 1-call explain & parity verification; produce `docs/quality/quality-evidence-report.md`.
- **Deliverables**: `scripts/*`, k6 test suite, independent verifier, and `quality-evidence-report.md` backed by raw logs.
- **Dependencies**: Phase 12.
- **Acceptance Criteria**: QA1 (`0.00` variance on 1M events w/ 3% dupes, 2% late), QA2 (`>= 2,000 EPS`, `p95 <= 100 ms` API ack), QA3 (`10k` customers `<= 10 min` + crash recovery), QA4 (`0` existing calculator edits), QA5 (`1`-call explain & `<= 1%` estimate parity) all empirically verified under `8 GB` memory limits.
- **Testing Requirements**: Full QA1–QA5 test suite execution + `scripts/verify-all.sh`.

---

### Phase 14 — Final Documentation and Defence Preparation
- **Objective**: Synchronize all Phase 0 documentation (`docs/`) with implemented reality, finalize `ai-usage-log.md` (`C11`), prepare live 15-minute demonstration scripts (`C12`), and conduct final CI/quality audit.
- **Requirements Covered**: C7, C9, C11, C12.
- **Prerequisites**: Phase 13.
- **Main Implementation Tasks**: Update ADRs from *Provisional* to *Validated* citing Phase 13 evidence; verify C4/ERD/API docs match final code; prepare seeded demo script (`2,000`->`batch`->`live spend`->`kill & restart batch`->`explain`->`dunning`->`webhook replay`); rehearse 15-minute defence.
- **Deliverables**: Finalized `docs/`, clean `README.md`, `ai-usage-log.md`, and defence runbook.
- **Dependencies**: Phase 13.
- **Acceptance Criteria**: Full repository clean-room `docker compose up --build` + `scripts/verify-all.sh` passes end-to-end; defence script runs within 15-minute presentation window.
- **Testing Requirements**: Final clean-build CI verification.
