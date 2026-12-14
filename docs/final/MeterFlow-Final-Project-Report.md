# MeterFlow — Final Project Report

**Project Title:** MeterFlow — Enterprise Usage-Based Billing Engine for SaaS and API Products  
**Version:** `0.1.0-SNAPSHOT`  
**Stack:** Java 21 LTS · Spring Boot 4.0.10 · Spring Modulith 2.0.8 · Spring Batch · PostgreSQL 17 · Flyway · Redis 7 · Thymeleaf + Chart.js  
**Repository Architecture:** Modular Monolith (14 Verified Spring Modulith Modules, 12 Versioned Flyway Migrations, 87 Schema Tables)  

> [!IMPORTANT]
> **Academic & Evidence Integrity Statement:** This report documents strictly what is implemented and verified in the MeterFlow repository. Quality benchmark sections clearly distinguish between executed **unit/slice tests (161/161 passing)**, **Testcontainers integration suites (13 `*IT.java` classes)**, **in-JVM micro-benchmarks** (`BillingQa3BenchmarkTest`, `LiveSpendBenchmarkTest`, `PricingBenchmarkTest`), and **pending Phase 13 full-stack PostgreSQL / `k6` load & 1M-event E2E harnesses** (marked `PARTIAL` / `NOT YET EXECUTED`). Where Phase 0 design sketches evolved during implementation, both the design rationale and implemented schema are documented transparently.

---

## Chapter 1 — Introduction

### 1.1 Background and Motivation

Modern SaaS, AI, and API platforms increasingly monetize consumption along multidimensional usage axes—API requests, LLM tokens, SMS messages, storage gigabytes, and active seats—rather than uniform flat monthly subscriptions. Building a usage-based billing engine is substantially more complex than traditional recurring billing because usage arrives continuously at high velocity, must be deduplicated deterministically, filtered and aggregated over arbitrary customer billing cycles, priced using multi-rule tier/commitment graphs, audited down to raw event identities, reconciled after delayed arrivals, and guarded by strict tenant isolation and idempotent state transitions.

MeterFlow was conceived and engineered as a production-oriented **usage-based billing engine** structured around a **Spring Modulith modular monolith**, combining transactional ACID correctness in PostgreSQL with Redis read acceleration, Spring Batch partitioned invoicing, immutable financial ledgers, local dunning/mock-payment workflows, authenticated webhook delivery, historical pricing plan simulation, and role-separated Admin Dashboard and Customer Portal UIs.

### 1.2 Why Usage-Based Billing Is Inherently Harder Than Fixed Subscriptions

Fixed-price billing multiplies a static plan price by a billing interval. Usage-based billing introduces nine interconnected distributed-systems and financial accounting challenges that MeterFlow explicitly models:

1. **Event Duplication & Client Retries:** Network timeouts cause telemetry SDKs to retry batch payloads. Without database-enforced idempotency scoped to `(organization_id, idempotency_key)` and canonical payload SHA-256 hashing (`payload_hash`), retries silently double-charge customers (`FR1`, `QA1`).
2. **Late-Arriving & Out-of-Order Events:** Distributed producers emit events out of timestamp order or across billing-period boundaries. Events arriving within a **72-hour post-close grace window** (`PT72H`) require late adjustment evaluation against immutable finalized invoices (`FR1`, `FR6`), while events beyond 72 hours are persisted as `EXPIRED_BEYOND_GRACE` for audit completeness without auto-billing.
3. **Configurable Tiered, Volume & Package Pricing:** Real products combine fixed recurring charges, graduated margin brackets, retroactive volume tiers, discrete rounding packages, per-seat counts, free allowances, and minimum spend commitments—each demanding `MathContext.DECIMAL128` (34-digit precision) intermediates and single-point `HALF_EVEN` rounding (`FR3`, `QA1`, `ADR-004`).
4. **Mid-Cycle Plan Upgrades & Downgrades:** Immediate upgrades/downgrades require time-fractioned proration credits and new-plan charges derived from exact remaining period seconds, whereas end-of-period changes schedule future version flips without prorating (`FR4`).
5. **Immutable Finalized History & Credit Ledgers:** Accounting regulations prohibit silently mutating a finalized invoice. Overcharges, disputes, prepaid top-ups, and expirations require append-only credit ledgers, FEFO grant allocation, formalized credit notes, and adjustment records (`FR6`).
6. **Billing Accuracy at Paisa/Cent Granularity:** Binary `float`/`double` rounding drift becomes material across millions of micro-events. `ArchitectureRulesTest` enforces compile/bytecode rules banning floating-point primitives outside `shared` (`QA1`, `C6`).
7. **Invoice Disputes & Calculation Explainability:** Every invoice line must explain the exact calculation tree, tier allocations, allowances, tax rate, and contributing `UsageAggregation` window in one API inspection (`FR5`, `QA5`).
8. **Near-Real-Time Live Spend Estimation:** Customers expect budget alerts (`50%`, `80%`, `100%`) and period-to-date cost estimates within 60 seconds of ingestion (`FR7`, `QA5`) without querying or mutating finalized invoice rows.
9. **Failure Recovery Without Duplicate Billing:** Crashing halfway through billing 10,000 customers must restart from durable PostgreSQL checkpoints without issuing duplicate invoices (`FR5`, `QA3`).

### 1.3 Objectives, Scope, Target Users, and Limitations

| Dimension | Definition |
|---|---|
| **Core Objective** | Build an auditable, modular, multi-tenant, high-integrity usage-based billing platform supporting BDT and USD without paid external dependencies. |
| **Target Users** | (1) **Platform / SaaS Organization Operators & Finance Teams** (`OWNER`, `ADMIN`, `BILLING_ADMIN`, `FINANCE`, `DEVELOPER`, `VIEWER`, `PLATFORM_ADMIN`); (2) **Subscribed End Customers** consuming metered products and monitoring live spend/invoices/payments via Portal or API. |
| **In-Scope Capabilities** | Authentication & multi-tenant org isolation (`Phase 2`), Metric Catalogue & batch ingestion (`Phase 3`), 5-strategy aggregation engine (`Phase 4`), Pluggable Pricing Engine (`Phase 5`), Subscription lifecycle & proration (`Phase 6`), Spring Batch billing & VAT invoicing (`Phase 7`), Prepaid credit ledger & disputes (`Phase 8`), Live spend & threshold alerts (`Phase 9`), Mock payment gateway & Day 1/3/7 dunning (`Phase 10`), HMAC webhooks & plan simulator (`Phase 11`), Admin Dashboard & Customer Portal (`Phase 12`). |
| **Explicitly Out of Scope** | Real third-party payment gateway integration (Stripe/SSLCommerz), automated cross-currency FX conversion (`BDT <-> USD`), real email/SMS SMTP/Twilio delivery gateways, Kubernetes microservices orchestration, and external PCI-DSS Level 1 certification. |
| **Key Documented Limitations** | Full live Docker PostgreSQL + `k6` end-to-end execution of QA1 (1M events), QA2 (`2,000 EPS`), and QA3 (10,000 live DB customers) could not complete under the constrained local VM (`3 CPUs / ~1.7 GiB Docker RAM`); `C10` unseen instructor checkpoint has not yet occurred; repository Git history begins at Phase 0–12 consolidation commit [`fe274aa`](../../pom.xml). See [Limitations and Future Work](limitations-and-future-work.md). |

---

## Chapter 2 — Requirements Analysis

### 2.1 Functional Requirements (FR1–FR10)

| ID | Requirement | Key Rules & Scope |
|---|---|---|
| **FR1** | Event Ingestion | Batch ingestion up to 1,000 events per request (`202` / `207`), `(organization_id, idempotency_key)` + SHA-256 `payload_hash` deduplication, async outbox processing, `<= 72h` late adjustment classification, `> 72h` audit-only expiration. |
| **FR2** | Billable Metrics | `SUM`, `COUNT`, `MAXIMUM`, `UNIQUE_COUNT` (exact distinct hash tracking), `LATEST_VALUE`; dynamic JSON `MetricFilter` predicates (`EQ`, `NEQ`, `IN`, `NOT_IN`, `PREFIX`, `EXISTS`, `GT`, `LT`) without core code edits. |
| **FR3** | Pricing Engine | 6 built-in charge types (`FLAT_FEE`, `PER_UNIT`, `GRADUATED_TIER`, `VOLUME_TIER`, `PACKAGE`, `PER_SEAT`), `FreeAllowance`, `MinimumCommitment`, BDT/USD isolation, extensible `ChargeCalculator` SPI. |
| **FR4** | Subscription Management | Create, activate, trial lifecycle (`TRIALING -> ACTIVE/EXPIRED/CANCELLED`), pause/resume, cancel, immediate upgrades/downgrades with seconds-based proration, end-of-period scheduled changes, immutable `subscription_history`. |
| **FR5** | Billing Run | Spring Batch chunk-partitioned engine, restartability without duplicate invoices, draft creation & finalization, VAT rules (`EXCLUSIVE`/`INCLUSIVE`), automatic credit application, single-call invoice calculation trace. |
| **FR6** | Credits & Corrections | Prepaid credit wallets (`credit_accounts`), append-only signed `credit_ledger_entries`, FEFO `credit_grants`, expirations, invoice credit notes, disputes, approval-gated correction requests, late-event adjustments. |
| **FR7** | Live Spend Monitoring | Period-to-date estimated charges updated within `PT60S` (cache TTL + worker refresh), budget limits, `50%`/`80%`/`100%` deduplicated threshold alerts (`uq_bta_dedup`), explicit `ESTIMATE` vs invoice disclosure. |
| **FR8** | Payments & Dunning | `PaymentProvider` abstraction + configurable `MockPaymentProvider`, idempotent payment attempts, automatic Day `1`, `3`, `7` retries, `ACTIVE -> PAST_DUE -> SUSPENDED` account/subscription progression and payment reactivation. |
| **FR9** | Webhooks & Reliability | Tenant webhook registration, SSRF & DNS-rebinding guards, AES-256-GCM secret encryption + rotation, `HMAC-SHA256` signatures (`invoice.finalised`, `payment.failed`, `usage.threshold_reached`), exponential backoff (`7` max attempts), manual replay. |
| **FR10** | Plan Versions & Simulation | Immutable `PUBLISHED` plan versions (`409` on mutation), pinned subscription versions, deliberate plan migration, historical pricing simulator comparing candidate vs original plan version without altering invoices. |

### 2.2 Quality Attributes (QA1–QA5) & Common Engineering Requirements (C1–C12)

- **QA1 (Accuracy):** `1,000,000` usage events (`3%` duplicates, `2%` late) yielding `0` duplicate billing and `0.00` paisa/cent delta against an independent reference calculator.
- **QA2 (Ingestion Throughput):** `>= 2,000 EPS` sustained with synchronous API acknowledgement `p95 <= 100 ms` and async aggregation lag bounded well below `60 s`.
- **QA3 (Billing Batch Performance):** `10,000` customer invoices generated accurately in `<= 10 minutes` (`<= 600 s`) within the `~3.3 GiB` containerized laptop budget.
- **QA4 (Pricing Agility):** Adding a new charge strategy without editing any existing calculator or core loop.
- **QA5 (Transparency & Estimate Parity):** One-call trace endpoint explaining invoice computation + live spend estimate within `<= 1%` (`0.00%` observed in parity tests) of finalized totals for identical usage.
- **C1–C12 Cross-Cutting Rules:** One-command Docker Compose (`C1`), typed `@Validated` configs & `.env.example` (`C2`), OpenAPI + Spring Security RBAC + RFC 9457 `ProblemDetail` + pagination (`C3`), Actuator + Micrometer + JSON logging + `correlationId` (`C4`), Test pyramid + Testcontainers (`C5`), Spring Modulith + ArchUnit (`C6`), C4/ADRs/ATAM (`C7`), Pattern justification (`C8`), Empirical quality evidence (`C9`), Instructor checkpoint (`C10`), Incremental Git/AI logs (`C11`), 15-minute live defence (`C12`).

### 2.3 Verified Requirements Traceability Matrix

| Req ID | Implemented Module & Key Classes | Verification Method | Evidence Status | Overall Status |
|---|---|---|---|---|
| **FR1** | `metering`: `UsageIngestionController`, `BatchIngestionService`, `JdbcUsageEventStore`, `UsageOutboxScheduler`, `LateArrivalClassifier` | `BatchIngestionServiceTest`, `UsageOutboxRelayTest`, `Phase3MeteringAndIngestionIT`, `scripts/performance/ingestion-load.js` | Unit/slice + Testcontainers PG/Redis PASS; QA2 live `k6` & QA1 1M PG run NOT YET EXECUTED | **Implemented (Unit/IT Verified; Load Pending)** |
| **FR2** | `metering`: `MetricCatalogueService`, `MetricFilterEvaluator`, `IncrementalAggregationService`, `JdbcAggregationStore` | `MetricCatalogueServiceTest`, `AggregationAlgorithmsAndFiltersTest`, `Phase4AggregationEngineIT` | Unit + Testcontainers PG PASS; `aggregation-load.js` NOT EXECUTED | **Implemented (Unit/IT Verified)** |
| **FR3** | `catalogue`: `PricingCalculationEngine`, `ChargeCalculatorRegistry`, 6 strategy classes, `PlanChargeComposite`, `PricingBreakdownVisitor` | `PricingStrategiesUnitTest`, `PricingExtensionAndContractTest`, `Phase5PricingEngineIT`, `PricingBenchmarkTest` | Unit + SPI Open/Closed test + PG IT PASS | **Implemented & Verified** |
| **FR4** | `subscription`: `SubscriptionManagementService`, `SubscriptionStateMachine`, `ProrationCalculator`, `SubscriptionLifecycleBatchProcessor` | `SubscriptionDomainTest`, `SubscriptionServiceTest`, `SubscriptionControllerSliceTest`, `Phase6SubscriptionEngineIT` | Unit + Slice + Testcontainers PG PASS | **Implemented & Verified** |
| **FR5** | `invoicing`: `BillingBatchConfiguration`, `BillingPartitioner`, `BillingWorkerProcessor/Writer`, `InvoiceFinalizer`, `TaxCalculator`, `InvoiceTraceVisitor` | `InvoicingDomainAndTaxTest`, `InvoicingServiceAndBatchUnitTest`, `Phase7BillingEngineIT`, `BillingQa3BenchmarkTest` | Unit + Batch IT PASS; in-JVM `10,000` benchmark `0.6853 s`; live 10k PG run PENDING | **Implemented (Unit/IT/In-JVM Verified; Live 10k PG Pending)** |
| **FR6** | `credits`: `CreditAccountAndGrantService`, `CreditApplicationService`, `FefoGrantAllocator`, `CreditNoteService`, `DisputeAndCorrectionService`, `LateEventAdjustmentService` | `CreditsDomainAndLedgerTest`, `CreditsApplicationServicesTest`, `CreditsControllerSliceTest`, `Phase8CreditsEngineIT` | Immutable DB triggers + Unit + Slice + PG IT PASS | **Implemented & Verified** |
| **FR7** | `livespend`, `notification`: `LiveSpendCalculationService`, `LiveSpendCacheService` (`PT60S`), `BudgetThresholdEvaluationService`, `LiveSpendRefreshWorker` | `LiveSpendDomainAndThresholdTest`, `LiveSpendServicesAndQa5ReconciliationTest`, `Phase9LiveSpendEngineIT`, `LiveSpendBenchmarkTest` | In-JVM `0.0000%` variance vs invoice, `2,000` evals `p99=1.67 ms` PASS; `k6` load PENDING | **Implemented (In-JVM/IT Verified; Live k6 Pending)** |
| **FR8** | `payments`: `PaymentExecutionService`, `MockPaymentProvider`, `DunningService`, `DunningRetryScheduler` | `PaymentsDomainAndMockProviderTest`, `PaymentsAndDunningWorkflowTest`, `PaymentsControllerSliceTest`, `Phase10PaymentsAndDunningEngineIT` | Unit + Slice + PG IT PASS | **Implemented & Verified** |
| **FR9** | `webhook`: `WebhookEndpointService`, `WebhookUrlValidator`, `JdkWebhookDnsResolver`, `AesGcmSecretEncryptor`, `WebhookHmacSigner`, `WebhookDeliveryService` | `WebhookDomainAndSsrfSecurityTest`, `WebhookDeliveryAndReplayWorkflowTest`, `WebhookControllerSliceTest`, `Phase11WebhooksAndSimulationEngineIT` | Unit + SSRF tests + Slice + PG IT PASS | **Implemented & Verified** |
| **FR10** | `catalogue`, `simulation`: `PricingCatalogueService`, `PricingSimulationService`, `PricingRuleExplainer`, `SimulationComparisonCalculator` | `PricingExtensionAndContractTest`, `PricingSimulationUnitAndWorkflowTest`, `PricingSimulationControllerSliceTest`, `Phase11WebhooksAndSimulationEngineIT` | Unit + Slice + PG IT PASS | **Implemented & Verified** |
| **QA1** | `metering`, `catalogue`, `invoicing`, `Qa1DatasetGenerator`, `Qa1ReferenceCalculator` | Component unit/IT checks + standalone QA1 harness created | Sub-1M component accuracy PASS; **full 1M PG run NOT YET EXECUTED** | **Partial (Harness Built; 1M Run Pending)** |
| **QA2** | `JdbcUsageEventStore` (`UNNEST`), chunked `outbox_events`, Hikari `30` pool | `BatchIngestionServiceTest`, `Phase3MeteringAndIngestionIT`, `ingestion-load.js` | Single-node functional IT PASS; **2,000 EPS sustained `k6` benchmark NOT YET EXECUTED** | **Partial (Architecture Ready; Live Load Pending)** |
| **QA3** | `BillingBatchConfiguration` (`gridSize=8`, `chunk=50`, `threads=4`) | `Phase7BillingEngineIT`, `BillingQa3BenchmarkTest` | `0.6853 s` (`14,592.5 cust/s`, `16 MB` heap delta) in-JVM PASS; **live PG 10k run NOT YET EXECUTED** | **Partial (In-JVM Verified; Live PG Pending)** |
| **QA4** | `ChargeCalculator` SPI + `ChargeCalculatorRegistry` DI discovery | `PricingExtensionAndContractTest` (`CustomPeakSurchargeStrategy`) | Direct JUnit verification PASS | **Verified** |
| **QA5** | `GET /api/v1/invoices/{id}/trace` + `LiveSpendCalculationService` | `LiveSpendServicesAndQa5ReconciliationTest`, `Phase7BillingEngineIT` | `0.0000%` error on EXCLUSIVE (`3220.00 BDT`) & INCLUSIVE (`2800.00 BDT`) | **Verified** |
| **C1–C8** | `compose.yaml`, `.env.example`, `.github/workflows/ci.yml`, `SecurityConfig`, `GlobalExceptionHandler`, `ArchitectureRulesTest`, `ModularityTests`, `docs/` | `ConfigurationPropertiesValidationTest`, `ArchitectureRulesTest` (`24/24`), `ModularityTests` (`1/1`), `ProdSecurityProfileIT` | Verified by tests & configs | **Verified** |
| **C9** | `docs/quality/`, `docs/implementation/phase-13/environment-and-hardware.md`, `docs/final/testing-and-quality-assurance.md` | Empirical artifact audit | Partial (`phase-13` VM constrained; live k6/1M pending) | **Partial** |
| **C10** | Extensibility proven via `ChargeCalculator` SPI; awaiting unseen instructor prompt | Pending instructor checkpoint | No instructor checkpoint record in repo | **Pending Instructor Input** |
| **C11** | Git commits `fe274aa`, `8f99a9a`; implementation/defect docs | `git log` inspection | Prior phase-by-phase commit history not preserved before import | **Partial** |
| **C12** | Complete defence suite in `docs/final/defence-preparation/` | Self-audit & local demo script verification | Materials authored; live oral delivery pending | **Ready for Oral Delivery** |

---

## Chapter 3 — System Analysis and Design

### 3.1 Architectural Choice: Modular Monolith vs. Microservices

MeterFlow intentionally rejects premature microservice decomposition in favor of an **enforced Spring Modulith Modular Monolith**:

- **ACID Consistency Across Financial Invariants:** Persisting a finalized invoice, decrementing a credit balance via `credit_ledger_entries`, recording a tax snapshot, and staging an outbox event occur in PostgreSQL without fragile two-phase commits (2PC) or eventual-consistency reconciliation gaps between separate billing/ledger microservices.
- **Zero Network Serialization Hop on Hot Calculation Loops:** Billing 10,000 customers reads pre-aggregated quantities and invokes `catalogue.PricingEngineApi` inside the same JVM, avoiding 10,000 HTTP round trips under the 8 GB RAM constraint.
- **Explicit Module Boundaries Under Mechanical Enforcement:** Spring Modulith (`ApplicationModules.verify()`) and 24 ArchUnit assertions in [`ArchitectureRulesTest`](../../src/test/java/com/meterflow/ArchitectureRulesTest.java) guarantee acyclic dependencies, disallow field injection, forbid cross-module internal repository/domain imports, and ban `float`/`double` outside `shared`.
- **Clean Extraction Path:** Asynchronous boundaries (`EventExternalization` via `outbox_events` and `event_publication`) and package-level `*.api` facades allow high-scale modules (such as `metering` ingestion workers or `webhook` dispatchers) to be extracted later without rewriting domain models.

### 3.2 Updated Module Architecture (14 Verified Modules)

The codebase implements **14 Spring Modulith modules** verified by [`ModularityTests`](../../src/test/java/com/meterflow/ModularityTests.java):

| Module | Primary Responsibility | Inbound API / Key Exposed Contracts |
|---|---|---|
| `shared` | Money (`BDT`/`USD`, `HALF_EVEN`), `ProblemDetailFactory`, Security JWT/CSRF, `OutboxWriter`, `AuditRecorder`, `CommandIdempotencyApi`, `ClockProvider`, `UuidV7Generator` | Foundation package with zero business module dependencies |
| `identity` | User profiles, BCrypt credentials, JWT access tokens, rotating opaque refresh tokens, rate-limited auth, session auth facade (`UiAuthenticationApi`) | `AuthController`, `UserProfileController`, `UiAuthenticationApi` |
| `customer` | Organizations (`CUSTOMER_SAAS` / tenant orgs), RBAC (`OWNER..VIEWER`), tenant permission policy, onboarding & platform org status | `RegistrationController`, `OrganizationController`, `PlatformOrganizationController`, `OrganizationAccessApi` |
| `metering` | Billable metric catalogue, high-throughput batch ingestion (`UNNEST`), SHA-256 payload idempotency, outbox relay, 5-type aggregation engine, `PT72H` late-arrival classification | `MetricCatalogueController`, `UsageIngestionController`, `UsageAggregationController`, `UsageAggregationQueryApi`, `MetricCatalogueApi` |
| `catalogue` | Pricing plans, immutable `PUBLISHED` versions, 6 `ChargeCalculator` strategies, `PlanChargeComposite`, `PricingBreakdownVisitor`, trace persistence | `PricingPlanController`, `PricingCalculationController`, `PricingEngineApi` |
| `subscription` | Trial lifecycle, active/paused/past-due/suspended/cancelled/expired state machine, period rollovers, immediate proration & scheduled changes, append-only history | `SubscriptionController`, `SubscriptionQueryApi`, `SubscriptionDunningApi` |
| `invoicing` | Partitioned Spring Batch billing runs, VAT/tax calculator (`EXCLUSIVE`/`INCLUSIVE`), sequential invoice numbering, immutable finalization, calculation traces | `BillingRunController`, `InvoiceController`, `TaxRuleController`, `InvoiceQueryApi`, `TaxEstimationApi` |
| `credits` | Prepaid `CreditAccount`, append-only `credit_ledger_entries`, FEFO grant expiry, credit notes, billing disputes, approval-gated corrections, late-event adjustments | `CreditAccountAndApplicationController`, `CreditNoteController`, `DisputeAndCorrectionController`, `CreditQueryApi` |
| `livespend` | Period-to-date cost estimator reusing Phase 5 `PricingEngineApi`, Redis `PT60S` estimate cache, customer budgets, deduplicated `50%`/`80%`/`100%` threshold alerts | `LiveSpendController`, `BudgetController`, `LiveSpendQueryApi` |
| `payments` | `PaymentProvider` SPI, configurable `MockPaymentProvider`, idempotent payment attempts, Day `1/3/7` persistent dunning schedule, account holds & reactivation | `PaymentController`, `DunningController`, `PlatformMockPaymentController`, `PaymentQueryApi` |
| `notification` | Persistent customer notifications triggered asynchronously via Modulith listeners for threshold alerts and payment/dunning events | `NotificationController`, `NotificationQueryApi` |
| `webhook` | Endpoint registration, SSRF & DNS-rebinding guards, AES-256-GCM encrypted secrets, `HMAC-SHA256` delivery & 7-step exponential backoff, manual replay | `WebhookEndpointController`, `WebhookDeliveryController`, `WebhookQueryApi` |
| `simulation` | Dry-run historical pricing comparisons across plan versions with line/total delta explanations (`0` invoice mutation) | `PricingSimulationController`, `PricingSimulationQueryApi` |
| `reporting` | Phase 12 Admin Dashboard (`/admin/**`), Customer Portal (`/portal/**`), Thymeleaf session UI auth (`/login`, `/register`), Chart.js analytics API (`/api/v1/reporting/**`) | `ReportingController`, `UiAuthController`, `AdminPortalController`, `CustomerPortalController` |

### 3.3 Updated C4 Container & Module Dependency Diagrams

```mermaid
C4Context
    title MeterFlow — Updated System Context & Container Architecture (Phases 1–12)
    Person(admin, "SaaS Admin / Finance Operator", "Manages metrics, pricing plans, billing runs, credits, dunning, and simulations via /admin or REST API")
    Person(customer, "Subscribed End Customer", "Monitors live spend, budgets, invoices, payments, and webhooks via /portal or API")
    Person(sdk, "Customer Telemetry Producer", "Submits usage batches with idempotency keys via POST /api/v1/usage-events/batch")
    System(app, "MeterFlow Modular Monolith", "Java 21 · Spring Boot 4.0.10 · Spring Modulith 2.0.8 · Spring Batch · Thymeleaf UI (14 Modules)")
    SystemDb(pg, "PostgreSQL 17", "Primary financial source of truth: 87 tables (V1–V12), immutability triggers, outbox_events, BATCH_*")
    SystemDb(redis, "Redis 7", "Short-lived cache: live-spend PT60S estimates, metric catalogue cache, auth rate limiters")
    System_Ext(webhook_rx, "Customer Webhook Receivers", "Receive HMAC-SHA256 signed invoice, payment, and threshold events")

    Rel(admin, app, "HTTPS / Session Cookie + CSRF or Bearer JWT")
    Rel(customer, app, "HTTPS / Session Cookie + CSRF or Bearer JWT")
    Rel(sdk, app, "HTTPS JSON Batch (<= 1,000 events) + Bearer JWT")
    Rel(app, pg, "JDBC / JPA / Flyway / Spring Batch")
    Rel(app, redis, "Lettuce / Spring Cache")
    Rel(app, webhook_rx, "HTTPS POST + X-MeterFlow-Signature + SSRF/DNS Guard")
```

```mermaid
flowchart LR
    reporting --> identity & customer & metering & catalogue & subscription & invoicing & credits & livespend & payments & notification & webhook & simulation
    simulation --> catalogue & invoicing & metering & customer
    webhook --> customer & invoicing & payments & livespend
    notification --> customer & livespend & payments
    payments --> customer & invoicing & subscription
    livespend --> customer & metering & catalogue & subscription & invoicing & credits
    credits --> customer & invoicing & metering
    invoicing --> customer & metering & catalogue & subscription
    subscription --> customer & catalogue
    catalogue --> customer & metering
    metering --> customer
    customer --> identity
    identity --> shared
    customer & metering & catalogue & subscription & invoicing & credits & livespend & payments & notification & webhook & simulation & reporting --> shared
```

### 3.4 Asynchronous Event, Outbox & Batch Transaction Architecture

MeterFlow protects API latency and guarantees delivery using two complementary persistence mechanisms:

1. **Dual Transactional Outbox:** High-throughput ingestion writes compact envelopes into `outbox_events` (`V3`, claimed via `FOR UPDATE SKIP LOCKED` by `UsageOutboxScheduler`), while domain state changes (`InvoiceFinalizedEvent`, payment/dunning events, budget threshold breaches) publish Spring Modulith `ApplicationEvent`s backed by `event_publication` (`V1`) with JDBC outbox support (`JdbcOutboxService`).
2. **Transaction Boundaries:**
   - **Ingestion TX (`REQUIRES_NEW` / HTTP boundary):** Validates envelope + caches, bulk inserts into `usage_events` via PostgreSQL `UNNEST ... ON CONFLICT DO NOTHING RETURNING`, records conflicts, and commits chunked `outbox_events` in single-digit milliseconds without touching `usage_aggregations` or `invoices`.
   - **Billing Chunk TX (`Spring Batch`):** Processes `50` customers per partition chunk (`8` partitions, `4` worker threads default), resolves closed periods, reads `usage_aggregations`, invokes `PricingEngineApi` + `TaxCalculator`, inserts immutable `invoices` (`UNIQUE` guarded), records `event_publication`, and marks `billing_run_items` `SUCCEEDED`. Fault tolerance isolates single-customer exceptions to `FAILED` without rolling back healthy neighbors.

### 3.5 Security Architecture & Deployment Topology

- **Dual-Channel Authentication (`SecurityConfig`):** API routes (`/api/v1/**`) run stateless Bearer JWT authentication returning `401` JSON RFC 9457 (`RestAuthenticationEntryPoint`), whereas browser portals (`/admin/**`, `/portal/**`) use `HttpSession` (`METERFLOW_SESSION`, `HttpOnly`, `SameSite=Lax`) with Spring Security 7 XOR/SPA CSRF protection and HTML error redirects (`/login`, `/unauthorized`, `/forbidden`, `/session-expired`).
- **Tenant Isolation (IDOR Defense):** Every tenant-owned query derives or validates `organizationId` via [`CurrentActorAccessor`](../../src/main/java/com/meterflow/shared/api/CurrentActorAccessor.java) and [`OrganizationAccessApi`](../../src/main/java/com/meterflow/customer/api/OrganizationAccessApi.java).
- **8 GB Laptop Deployment Envelope (`compose.yaml`):** 3 containers (`postgres:17-alpine` `1024m`, `redis:7-alpine` `256m`, `meterflow-app` `2048m`, `-Xms256m -Xmx1280m`) fitting comfortably alongside host OS/IDE processes.

---

## Chapter 4 — Database Design

### 4.1 Flyway Schema Evolution (`V1`–`V12`, 87 Tables)

All schema changes reside cleanly in sequential migrations `src/main/resources/db/migration/V1` through [`V12`](../../src/main/resources/db/migration/V12__widen_idempotency_scope_type.sql) with zero modifications to previously applied migrations:

| Migration | Scope | Notable Tables Created / Altered |
|---|---|---|
| `V1` | Infrastructure baseline | `event_publication` (Spring Modulith), Spring Batch `BATCH_*` metadata tables |
| `V2` | Identity & multi-tenancy | `users`, `refresh_tokens`, `organizations`, `organization_memberships`, `audit_logs` |
| `V3` | Metric catalogue & ingestion | `metric_definitions`, `metric_filters`, `usage_events`, `outbox_events` |
| `V4` | Aggregation engine | `usage_aggregations`, `usage_aggregation_events`, `usage_aggregation_distinct_values`, `usage_aggregation_revisions`, `aggregation_runs`, `aggregation_checkpoints` |
| `V5` | Configurable pricing engine | `pricing_plans`, `pricing_plan_versions`, `pricing_components`, `charge_configurations`, `tier_definitions`, `free_allowances`, `minimum_commitments`, `pricing_calculations`, `pricing_calculation_lines`, `pricing_calculation_tier_allocations` |
| `V6` | Subscription lifecycle | `command_idempotency` (`idempotency_records`), `trial_configurations`, `subscriptions`, `subscription_periods`, `subscription_changes`, `proration_adjustments`, `subscription_history` |
| `V7` | Billing & VAT invoicing | `tax_rules`, `billing_runs`, `billing_run_items`, `invoices` (`fn_prevent_*` immutability triggers), `invoice_lines`, `invoice_tax_lines`, `invoice_history`, `invoice_proration_consumptions` |
| `V8` | Prepaid credits & corrections | `credit_accounts`, `credit_ledger_entries`, `credit_grants`, `credit_expirations`, `credit_applications`, `credit_notes`, `credit_note_lines`, `disputes`, `correction_requests`, `credit_reversals`, `refund_records`, `late_event_adjustments` |
| `V9` | Live spend, budgets & notifications | `customer_budgets`, `spend_estimates`, `budget_threshold_alerts`, `notifications` |
| `V10` | Payments & dunning | `customer_payment_accounts`, `payments`, `payment_attempts`, `dunning_records`, `payment_retries` |
| `V11` | Webhooks & pricing simulator | `webhook_endpoints`, `webhook_endpoint_subscriptions`, `webhook_endpoint_secrets`, `webhook_events`, `webhook_deliveries`, `webhook_delivery_attempts`, `webhook_replay_requests`, `pricing_simulations`, `pricing_simulation_lines` |
| `V12` | Defect remediation (`DEF-002`) | Widens `idempotency_records.scope_type` from `VARCHAR(50)` to `VARCHAR(100)` (`SUBSCRIPTION_CHANGE:<uuid>` 55 chars, `BUDGET_CREATE:<uuid>` 54 chars) |

### 4.2 Divergence Between Phase 0 Design Sketch and Final Implementation

During Phase 2–12 engineering, several intentional refinements over the Phase 0 `docs/database/erd.md` draft were made and preserved consistently across migrations and code:

1. **Tenant vs. End-Customer Identity:** Phase 0 ERD sketched separate `customers`, `roles`, `customer_users`, and `api_keys` tables. Implementation consolidated platform operators and SaaS tenant organizations into `users`, `organizations`, and `organization_memberships` (`OrganizationRole` enum in `V2`), while scoped metered end-customers operate by immutable UUID (`customer_id`) within an `organization_id` boundary. Persistent machine API keys were intentionally omitted in favor of short-lived JWT Bearer credentials (documented in [Limitations](limitations-and-future-work.md)).
2. **Append-Only Credit Ledger Table Naming:** Phase 0 named the ledger `credit_transactions`; `V8` splits custody cleanly into `credit_ledger_entries` (signed entries), `credit_grants` (FEFO lots), `credit_applications`, and `credit_reversals`.
3. **Invoice Idempotency Scoping:** `usage_events` enforces `uq_usage_events_org_idempotency UNIQUE (organization_id, idempotency_key)` (`V3`), and active periodic invoices enforce partial uniqueness `uq_invoice_active_sub_period` (`V7`).

### 4.3 Conceptual Entity-Relationship Overview

```mermaid
erDiagram
    organizations ||--o{ organization_memberships : "has members"
    users ||--o{ organization_memberships : "belongs to"
    organizations ||--o{ metric_definitions : "owns"
    metric_definitions ||--o{ metric_filters : "defines"
    organizations ||--o{ usage_events : "ingests (org_id, idempotency_key)"
    metric_definitions ||--o{ usage_aggregations : "aggregates into"
    organizations ||--o{ pricing_plans : "configures"
    pricing_plans ||--o{ pricing_plan_versions : "immutable snapshots"
    pricing_plan_versions ||--o{ pricing_components : "contains charges"
    pricing_plan_versions ||--o{ subscriptions : "governs"
    subscriptions ||--o{ subscription_periods : "tracks cycles"
    subscriptions ||--o{ invoices : "billed via"
    invoices ||--o{ invoice_lines : "itemizes"
    invoices ||--o{ invoice_tax_lines : "taxes"
    credit_accounts ||--o{ credit_ledger_entries : "append-only ledger"
    invoices ||--o{ credit_applications : "settled by credits"
    invoices ||--o{ payments : "paid by"
    payments ||--o{ payment_attempts : "tracks attempts"
    invoices ||--o{ dunning_records : "triggers dunning"
    dunning_records ||--o{ payment_retries : "Day 1/3/7 schedule"
    webhook_endpoints ||--o{ webhook_deliveries : "dispatches signed events"
```

### 4.4 Performance Indexing & Immutability Mechanisms

- **UUIDv7 Primary Keys ([`UuidV7Generator`](../../src/main/java/com/meterflow/shared/api/UuidV7Generator.java)):** Time-ordered 128-bit UUIDs keep primary-key B-tree insertions append-right instead of causing random UUIDv4 page splits on `usage_events`.
- **PostgreSQL `UNNEST` Batch Insertion ([`JdbcUsageEventStore`](../../src/main/java/com/meterflow/metering/infrastructure/JdbcUsageEventStore.java)):** Inserts up to 1,000 events in one SQL statement using `ON CONFLICT (organization_id, idempotency_key) DO NOTHING RETURNING`, eliminating Hibernate entity tracking overhead and GIN indexing on raw `usage_events.properties`.
- **Trigger-Level Financial Immutability:** `V7` and `V8` install PostgreSQL PL/pgSQL triggers (`fn_prevent_*`) that reject mutating updates/deletes on finalized `invoices`, `invoice_lines`, `invoice_tax_lines`, `credit_ledger_entries`, `credit_notes`, and `credit_note_lines`.

---

## Chapter 5 — System Architecture & Engineering Design Summary

MeterFlow unifies its cross-cutting decisions across six preserved ADRs ([`ADR-001`..`ADR-006`](../adr/ADR-001-modular-monolith.md)), strict `Money` precision (`DECIMAL128` intermediates + single `HALF_EVEN` scale-2 rounding), and structural verification gates (`ModularityTests` + 24 rules in `ArchitectureRulesTest`). Full pattern mappings and ADR trade-off analyses are consolidated in [Design Patterns and Architecture Decisions](design-patterns-and-architecture-decisions.md).

---

## Chapter 6 — Detailed System Implementation by Module

### 6.1 Identity & Customer Management (`identity`, `customer`)
- **Identity Lifecycle:** Handles registration (`POST /api/v1/auth/register`), login (`POST /api/v1/auth/login`), refresh token rotation with theft-family revocation (`TokenFamilyRevocationService`), logout, and user profile/password updates (`UserProfileController`). Authentication endpoints apply IP/account sliding rate limiting (`AuthRateLimiter`).
- **Customer Organizations & RBAC:** Supports multi-org memberships (`OrganizationRole`: `OWNER`, `ADMIN`, `BILLING_ADMIN`, `FINANCE`, `DEVELOPER`, `VIEWER`), platform administrator status controls (`PlatformOrganizationController`), and strict tenant scoping (`OrganizationPermissionPolicy`, `OrganizationAccessApi`).

### 6.2 Metric Catalogue & Usage Event Ingestion (`metering` — Phase 3)
- **Metric Catalogue:** Manages metric lifecycle (`ACTIVE`, `ARCHIVED`) via `MetricCatalogueController` (`/api/v1/metrics`), enforcing type invariants (`UNIQUE_COUNT` requires `eventProperty`; numeric metrics validate property typing) and dynamic `MetricFilter` predicates (`EQ`, `NEQ`, `IN`, `NOT_IN`, `PREFIX`, `EXISTS`, `GT`, `LT`).
- **Batch Ingestion & Idempotency:** `UsageIngestionController` (`POST /api/v1/usage-events/batch`) validates up to `1,000` events (`BatchIngestionService`). Duplicate keys matching the canonical SHA-256 `payload_hash` yield `DUPLICATE_IGNORED`, mismatched payloads trigger `IDEMPOTENCY_CONFLICT` (`207 Multi-Status` when mixed), and newly inserted rows commit alongside chunked `outbox_events`.

### 6.3 Usage Aggregation Engine (`metering` — Phase 4)
- **Incremental & Exact Aggregation:** `UsageOutboxScheduler` polls pending outbox batches (`FOR UPDATE SKIP LOCKED`), evaluates `MetricFilterEvaluator`, and persists deterministic results for `SUM`, `COUNT`, `MAXIMUM`, `UNIQUE_COUNT` (exact deduplication via `usage_aggregation_distinct_values`), and `LATEST_VALUE` (guarded by timestamp + UUIDv7 tie-breaker).
- **Late Arrivals & Recomputation:** `LateArrivalClassifier` flags events past closed period boundaries (`PT72H` grace window -> `LATE_WITHIN_GRACE`; `> 72h` -> `EXPIRED_BEYOND_GRACE`). `AggregationCatchupService` and `/api/v1/usage/aggregations/recompute` manage `aggregation_runs`, checkpoints, and revision logs.

### 6.4 Configurable Pricing Engine (`catalogue` — Phase 5)
- **Immutable Plan Versioning:** `PricingPlanController` manages plans and versions (`DRAFT -> PUBLISHED -> ARCHIVED`), preventing edits once `PUBLISHED`.
- **Strategy + Template Method + Composite + Visitor:** `ChargeCalculatorRegistry` auto-wires `ChargeCalculator` beans (`FLAT_FEE`, `PER_UNIT`, `GRADUATED_TIER`, `VOLUME_TIER`, `PACKAGE`, `PER_SEAT`). `AbstractChargeCalculator` enforces shared currency, free-allowance deduction, `DECIMAL128` intermediates, and single `HALF_EVEN` minor-unit rounding. `PlanChargeComposite` evaluates components and plan-level `MinimumCommitmentNode`s, while `PricingBreakdownVisitor` and `ChargeExplanationVisitor` materialize per-line traces (`pricing_calculations`, `pricing_calculation_lines`, `pricing_calculation_tier_allocations`).

### 6.5 Subscription Management (`subscription` — Phase 6)
- **Lifecycle & State Machine:** `SubscriptionStateMachine` validates `PENDING`, `TRIALING`, `ACTIVE`, `PAUSED`, `PAST_DUE`, `SUSPENDED`, `CANCELLED`, and `EXPIRED` transitions (`SubscriptionController`).
- **Periods, Changes & Proration:** `BillingPeriodCalculator` maintains aligned `subscription_periods`. Immediate upgrades/downgrades invoke `ProrationCalculator` (exact second-ratio fractions on recurring flat/seat components); end-of-period changes schedule future execution via `SubscriptionLifecycleBatchProcessor`. Every mutation appends to `subscription_history`.

### 6.6 Billing Engine & Invoice Management (`invoicing` — Phase 7)
- **Spring Batch Pipeline:** `BillingRunService` launches `BillingBatchConfiguration` (`BillingRunPreparationTasklet` -> `BillingPartitioner` across `8` partitions / `4` workers / chunk `50` -> `BillingWorkerProcessor` & `BillingWorkerWriter` -> `BillingRunCompletionTasklet`), preserving restartability via `BATCH_*` metadata and `billing_run_items`.
- **Invoicing, Tax & Traceability:** `InvoiceDraftCalculator` merges recurring charges, aggregated usage charges, unconsumed prorations, and `TaxCalculator` rules (`EXCLUSIVE` and `INCLUSIVE` VAT). `JdbcInvoiceNumberAllocator` assigns tenant-sequential numbers, `InvoiceFinalizer` seals rows under PostgreSQL immutability triggers (`InvoiceFinalizedEvent`), and `GET /api/v1/invoices/{invoiceId}/trace` returns complete calculation lineage (`InvoiceTraceVisitor`).

### 6.7 Credits & Financial Corrections (`credits` — Phase 8)
- **Double-Entry Custody:** `CreditAccountAndGrantService` manages `ACTIVE`/`FROZEN`/`CLOSED` accounts per `(organization, customer, currency)`. Every grant (`FefoGrantAllocator` ordering earliest expiry first), expiration (`CreditExpirationScheduler`), invoice credit application (`CreditApplicationService`), and reversal writes signed rows to `credit_ledger_entries` with optimistic `@Version` + DB check constraints (`balance >= 0`).
- **Corrections Without History Mutation:** `CreditNoteService` issues draft-to-finalized credit notes against finalized invoices; `DisputeAndCorrectionService` tracks invoice disputes (`OPEN` -> `UNDER_REVIEW` -> `RESOLVED`/`REJECTED`/`CLOSED`) and approval-gated correction requests; `LateEventAdjustmentService` handles late-usage delta settlements (`<= 72h`).

### 6.8 Live Spend & Budget Alerts (`livespend`, `notification` — Phase 9)
- **Real-Time Estimation:** `LiveSpendCalculationService` queries current-period `UsageAggregationQueryApi`, `SubscriptionQueryApi`, `PricingEngineApi`, `TaxEstimationApi`, and `CreditQueryApi`, stamping responses explicitly as `ESTIMATE` and caching in Redis via `LiveSpendCacheService` (`PT60S` TTL, refreshed asynchronously by `LiveSpendRefreshWorker`).
- **Threshold Alerts & Notifications:** `BudgetService` and `BudgetThresholdEvaluationService` compute consumption ratios against `customer_budgets`, deduplicating `50%`, `80%`, and `100%` alerts via `uq_bta_dedup` (`budget_threshold_alerts`) before emitting notifications (`NotificationService`) and webhooks.

### 6.9 Payments & Dunning (`payments` — Phase 10)
- **Mock Provider & Payment Attempts:** `PaymentExecutionService` coordinates `MockPaymentProvider` (configurable deterministic decline/timeout/review/success rules via `PlatformMockPaymentController`), enforcing outstanding invoice balance validation, idempotency (`uq_payments_org_idempotency`), and immutable `payment_attempts`.
- **Day 1/3/7 Dunning & Suspension:** Initial payment failure opens a `dunning_records` workflow scheduling `payment_retries` at Day `1`, `3`, and `7` (`DunningRetryScheduler`). Payment recovery closes dunning and reactivates `PAST_DUE`/`SUSPENDED` subscriptions via `SubscriptionDunningApi`; exhaustion suspends the payment account and subscription.

### 6.10 Webhooks & Pricing Simulation (`webhook`, `simulation` — Phase 11)
- **Secure Webhook Delivery:** `WebhookEndpointController` persists endpoints with encrypted secrets (`AesGcmSecretEncryptor`) and enforces HTTPS (non-local profiles), URL validation (`WebhookUrlValidator`), and delivery-time DNS revalidation (`JdkWebhookDnsResolver`) against private/loopback SSRF targets. `WebhookDeliveryService` signs JSON envelopes (`X-MeterFlow-Signature: t=...,v1=<HMAC-SHA256>`), schedules up to 7 exponential retries (`60s` to `86400s`), and supports manual replay (`POST /api/v1/customer/webhook-deliveries/{deliveryId}/replay`).
- **Historical Pricing Simulator:** `PricingSimulationService` loads historical closed-period usage and compares the original invoice against any candidate `PricingPlanVersion` via read-only `PricingEngineApi` calls, persisting itemized variance and rule explanations (`PricingRuleExplainer`, `SimulationComparisonCalculator`) without mutating invoices.

### 6.11 Admin Dashboard & Customer Portal (`reporting` — Phase 12)
- **Server-Rendered Enterprise UI + Chart.js:** Built using Spring MVC + Thymeleaf (`src/main/resources/templates/`) + modular vanilla ES6 scripts and accessible CSS design tokens (`src/main/resources/static/`), backed by REST endpoints under `/api/v1/reporting/**` (`ReportingController`).
- **Role-Separated Portals:** Operators access 17 routes under `/admin/**` (Overview, Customers, Metrics, Usage Events, Aggregations, Pricing Plans, Subscriptions, Billing Runs, Invoices, Credits, Payments, Dunning, Webhooks, Simulator, Reports, Settings); end customers access 12 routes under `/portal/**` (Overview, Usage, Live Spend, Budgets, Subscriptions, Invoices, Payments, Credits, Webhooks, Notifications, Settings). All mutating UI forms pass through session authentication (`METERFLOW_SESSION`) + CSRF protection.

---

> **Cross-References:**
> - [Design Patterns & Architecture Decisions](design-patterns-and-architecture-decisions.md)
> - [Financial Correctness & Invariants](financial-correctness-and-invariants.md)
> - [Testing & Quality Assurance](testing-and-quality-assurance.md)
> - [Security & Reliability](security-and-reliability.md)
> - [Installation & Deployment](installation-and-deployment.md)
> - [API & Demonstration Guide](api-and-demonstration-guide.md)
> - [Development History & Change Request](development-history-and-change-request.md)
> - [Limitations & Future Work](limitations-and-future-work.md)
> - [15-Minute Defence Preparation](defence-preparation/presentation-outline.md)
