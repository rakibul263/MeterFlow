# System Architecture Overview

## 1. Architectural Style
MeterFlow is structured as a **Spring Modulith Modular Monolith** backed by **PostgreSQL** (financial system of record + transactional outbox + Spring Batch metadata) and **Redis** (live spend cache and lightweight read-through lookups).

Instead of splitting domain boundaries across network RPC calls or independent service databases, MeterFlow deploys as a single JVM process organized into **12 strict, acyclic Spring Modulith application modules**. Module encapsulation is verified automatically at build time (`ApplicationModules.verify()` and ArchUnit).

### Why a Modular Monolith over Microservices
1. **Transactional financial invariants**: Billing runs must atomically finalize invoices, consume pending usage adjustments, debit prepaid credit accounts, and emit outbox events without distributed 2-phase commits or saga compensation bugs across billing ledgers.
2. **8 GB RAM local runtime budget**: Running 8–10 JVM microservices, per-service databases, service discovery, and Kafka brokers on an 8 GB developer laptop would exhaust RAM before running k6 or 10k-customer Spring Batch benchmarks. A single Spring Boot JVM (~1.25 GB max heap / ~2 GB container limit) + PostgreSQL (1 GB) + Redis (256 MB) executes comfortably inside ~3.3 GB.
3. **Zero network serialization penalty on hot paths**: `invoicing` calls `catalogue`'s `PricingEngine` in-process at nanosecond method call cost during 10,000-customer billing runs.
4. **Enforced evolution seams**: Spring Modulith forbids direct access to another module's repositories or internal packages, meaning module extraction later only requires swapping an in-process Spring interface/event for an HTTP/Kafka adapter.

### When Future Migration to Distributed Services Would Become Necessary
Extracting specific modules into standalone services becomes justified **only when measured production bottlenecks** demand independent horizontal scaling or fault isolation:
1. **High-volume ingestion decoupling**: If sustained event ingestion climbs beyond single-cluster PostgreSQL write throughput (e.g., `> 20,000–50,000 EPS`), `metering` ingestion + outbox can be extracted behind a Kafka/partitioned-ingest tier without disturbing `invoicing` or `catalogue`.
2. **Untrusted external I/O isolation**: `webhook` delivery performs outbound HTTP calls to arbitrary customer endpoints; extracting `webhook` isolates thread/socket saturation from core billing runs.
3. **Independent deployment cadence**: When separate engineering teams own `invoicing` vs `customer/portal`.

---

## 2. Major Modules & Responsibilities

| Module | Package | Core Responsibility |
|---|---|---|
| **Identity** | `com.meterflow.identity` | Authentication (JWT, scoped API keys, UI sessions), RBAC (`SUPER_ADMIN`, `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER`), `CustomerUser` tenant binding. |
| **Customer** | `com.meterflow.customer` | Customer accounts, billing profiles, tax profiles, and spend budgets (`50%`, `80%`, `100%`). |
| **Metering** | `com.meterflow.metering` | High-throughput batch ingestion (`<= 1,000/req`), idempotency enforcement, configurable `MetricDefinition`/`MetricFilter`, async aggregation, and 72-hour late adjustment tracking. |
| **Catalogue** | `com.meterflow.catalogue` | Versioned immutable `PricingPlanVersion`s, `TaxRule`s, and the extensible Strategy/Composite `PricingEngine` (`FLAT_FEE`, `PER_UNIT`, `GRADUATED_TIER`, `VOLUME_TIER`, `PACKAGE`, `PER_SEAT`, plus custom calculators). |
| **Subscription** | `com.meterflow.subscription` | Subscription lifecycle state machine (`TRIALING`, `ACTIVE`, `PAUSED`, `PAST_DUE`, `SUSPENDED`, `CANCELLED`, `EXPIRED`), immediate/EOP changes, proration, and history. |
| **Invoicing** | `com.meterflow.invoicing` | Spring Batch partitioned billing runs, draft/finalized immutable `Invoice`s, line traceability, `CreditNote`s, `InvoiceAdjustment`s, and Redis-backed `LiveSpend` estimation. |
| **Payments** | `com.meterflow.payments` | Auditable `CreditAccount`/`CreditTransaction` ledger, mock payment gateway, Day 1/3/7 persistent dunning scheduler, suspension/reactivation triggers. |
| **Notifications** | `com.meterflow.notification` | Event-driven customer/operator notifications (`budget thresholds`, `payment failures`, `invoice finalized`) with template management and deduplication. |
| **Webhooks** | `com.meterflow.webhook` | Customer webhook endpoint registry, HMAC-SHA256 signing, exponential backoff delivery, attempt history, and manual replay. |
| **Simulation** | `com.meterflow.simulation` | Read-only historical usage replay and plan version cost comparison (`what-if` analysis). |
| **Reporting** | `com.meterflow.reporting` | Cross-module read-only analytics (MRR/revenue, usage trends, dunning aging, webhook reliability) for REST APIs and Thymeleaf dashboards. |
| **Shared** | `com.meterflow.shared` | Cross-cutting domain primitives (`Money`, `CurrencyCode`, `CurrentActor`, `ClockProvider`, pagination DTOs, RFC 9457 error metadata, `OutboxEvent` persistence helper). **Contains zero business logic.** |

---

## 3. Data Ownership & Communication Patterns

- **Logical Schema / Table Ownership**: Every database table belongs to strictly one module. Foreign keys across module boundaries reference IDs (UUIDs), while **cross-module JPA entity relationships (`@ManyToOne`, `@OneToMany`) are strictly forbidden**.
- **Synchronous In-Process Calls (`*.api`)**: Used when immediate transactional consistency or direct query composition is required (e.g., `invoicing` reading `PricingEngine` from `catalogue.api` or atomically reserving credits from `payments.api`). Modules expose only explicit public facades and immutable DTO records in `<module>.api`.
- **Asynchronous Event Communication**:
  - **Hot Ingestion Pipeline (`outbox_events`)**: `metering` writes `usage_events` + `outbox_events` in one transaction; `OutboxDispatcher` workers claim batches via `SELECT ... FOR UPDATE SKIP LOCKED` and drive async metric aggregation.
  - **Cross-Module Domain Events (`event_publication` via Spring Modulith)**: Modules publish domain events (`InvoiceFinalizedEvent`, `UsageAggregatedEvent`, `PaymentFailedEvent`, `PaymentSucceededEvent`, `DunningStateChangedEvent`, `UsageThresholdReachedEvent`, `CreditNoteIssuedEvent`) consumed asynchronously via `@ApplicationModuleListener` backed by Spring Modulith's transactional `event_publication` table for crash-safe at-least-once delivery.

---

## 4. Transaction Boundaries & Background Processing

| Workflow | Transaction Boundary | Locking / Concurrency Mechanism |
|---|---|---|
| **Usage Batch Ingestion** | Single ACID transaction per HTTP batch: `INSERT usage_events ON CONFLICT DO NOTHING` + `INSERT outbox_events`. | PostgreSQL unique index `(customer_id, idempotency_key)` serializes duplicates; zero locks on `invoices` or `usage_aggregations`. |
| **Async Event Aggregation** | Batched worker transaction per claimed outbox chunk (100–250 events). | `FOR UPDATE SKIP LOCKED` on `outbox_events`; conditional update / distinct-set `ON CONFLICT DO NOTHING` on `usage_aggregations`. |
| **Billing Run Chunk** | One Spring Batch chunk transaction (`chunkSize = 50` customers initially) per worker thread. | Partitioned disjoint customer sets; `@Version` on `CreditAccount`; `UNIQUE (subscription_id, billing_period_id)` on `invoices`. |
| **Credit Application** | Participates in invoice finalization transaction (`Propagation.MANDATORY` or `REQUIRED`). | `@Version` optimistic lock (plus bounded retry) on `credit_accounts` + `UNIQUE (reference_type, reference_id, transaction_type)` on `credit_transactions`. |
| **Dunning Retry Poller** | Per-due-retry transaction claimed via `FOR UPDATE SKIP LOCKED` (`@Scheduled` every 60s). | Prevents duplicate retry execution across workers; updates `PaymentAttempt`, `DunningRecord`, and next `PaymentRetry`. |
| **Webhook Delivery** | Claim due delivery (`PENDING`/`FAILED_RETRYING`) -> release DB connection during outbound HTTP call -> commit `WebhookAttempt` + next backoff state. | **Never hold a JDBC connection open during external HTTP I/O**; prevents pool exhaustion under slow customer servers. |

---

## 5. External Integrations & Deployment Model

- **External Usage-Producing Applications**: Push batched events over HTTPS/REST authenticated via scoped API Key (`X-API-Key`) or Bearer JWT.
- **Mock Payment Provider**: Encapsulated behind `PaymentProviderGateway` interface in `payments` (`MockPaymentProvider` simulates deterministic success, transient timeout, or hard decline based on test cards/rules without paid external APIs).
- **Customer Webhook Consumers**: Outbound HTTPS POST calls signed with `HMAC-SHA256` from `WebhookDeliveryWorker`.
- **Deployment Topology**: Single `compose.yaml` stack (`meterflow-app`, `postgres`, `redis`) executable with `docker compose up --build` on an 8 GB RAM host.

---

## 6. Proposed Maven Project Structure (Target Phase 1 Layout)

> **Phase 0 Constraint**: The directory structure below is the architectural target proposed for Phase 1 initialization. No Java files or Maven files are created during Phase 0.

```text
meterflow/
├── src/
│   ├── main/
│   │   ├── java/com/meterflow/
│   │   │   ├── MeterFlowApplication.java
│   │   │   ├── identity/
│   │   │   │   ├── api/              # Auth/User REST controllers, Security/Actor facades, DTOs
│   │   │   │   ├── application/      # AuthService, UserManagementService, ApiKeyService
│   │   │   │   ├── domain/           # User, Role, CustomerUser, ApiKey, PasswordPolicy
│   │   │   │   └── infrastructure/   # Spring Security filter chain, JPA repos, Token providers
│   │   │   ├── customer/
│   │   │   │   ├── api/              # Customer/Budget controllers, CustomerLookupApi, DTOs
│   │   │   │   ├── application/      # CustomerService, BudgetService, ProfileService
│   │   │   │   ├── domain/           # Customer, CustomerBillingProfile, CustomerTaxProfile, CustomerBudget
│   │   │   │   └── infrastructure/   # JPA repositories, Redis customer read-through cache
│   │   │   ├── metering/
│   │   │   │   ├── api/              # Usage ingestion & Metric controllers, UsageQueryApi, Events
│   │   │   │   ├── application/      # BatchIngestionService, OutboxUsageProcessor, AggregationService, LateEventClassifier
│   │   │   │   ├── domain/           # UsageEvent, MetricDefinition, MetricFilter, UsageAggregation, UsageAdjustment, FilterEvaluator
│   │   │   │   └── infrastructure/   # JdbcBatchUsageRepository, JPA repos, Metric cache
│   │   │   ├── catalogue/
│   │   │   │   ├── api/              # Plan/Version/Tax controllers, PricingEngineApi, ChargeCalculator SPI
│   │   │   │   ├── application/      # PlanCatalogueService, PricingPlanVersionService, PricingEvaluationService
│   │   │   │   ├── domain/           # PricingPlan, PricingPlanVersion, ChargeDefinition, PricingTier, ChargeCalculatorRegistry, Strategy calculators, Composite, Visitor
│   │   │   │   └── infrastructure/   # JPA repositories, Plan version immutable cache
│   │   │   ├── subscription/
│   │   │   │   ├── api/              # Subscription controllers, SubscriptionQueryApi, Lifecycle events
│   │   │   │   ├── application/      # SubscriptionLifecycleService, PlanChangeService, ProrationService, PeriodRolloverScheduler
│   │   │   │   ├── domain/           # Subscription, SubscriptionItem, SubscriptionChange, SubscriptionPeriod, SubscriptionHistory, StateMachine
│   │   │   │   └── infrastructure/   # JPA repositories, Dunning/Payment event listeners
│   │   │   ├── invoicing/
│   │   │   │   ├── api/              # BillingRun/Invoice/CreditNote/LiveSpend controllers, InvoiceFinalizedEvent, UsageThresholdReachedEvent
│   │   │   │   ├── application/      # BillingRunOrchestrator, InvoiceFinalizationService, CreditNoteService, LiveSpendService
│   │   │   │   ├── domain/           # Invoice, InvoiceLine, InvoiceLineEventReference, InvoiceAdjustment, CreditNote, BillingRun, BillingPeriod
│   │   │   │   └── infrastructure/   # Spring Batch Job/Partitioner/Reader/Processor/Writer, Redis live-spend cache, JPA repos
│   │   │   ├── payments/
│   │   │   │   ├── api/              # Payment/Credit/Dunning controllers, CreditApplicationService, Payment/Dunning events
│   │   │   │   ├── application/      # PaymentCollectionService, CreditLedgerService, DunningSchedulerService
│   │   │   │   ├── domain/           # Payment, PaymentAttempt, CreditAccount, CreditTransaction, DunningRecord, PaymentRetry, PaymentProviderGateway
│   │   │   │   └── infrastructure/   # MockPaymentProvider, JPA repositories, Retry poller
│   │   │   ├── notification/
│   │   │   │   ├── api/              # Notification preference/history endpoints
│   │   │   │   ├── application/      # NotificationDispatchService, DomainEventNotificationListener
│   │   │   │   ├── domain/           # Notification, NotificationTemplate, NotificationPreference
│   │   │   │   └── infrastructure/   # JPA repositories, Log/SMTP-stub sender
│   │   │   ├── webhook/
│   │   │   │   ├── api/              # Webhook endpoint/delivery/replay controllers
│   │   │   │   ├── application/      # WebhookRegistryService, WebhookDeliveryService, HmacSigner
│   │   │   │   ├── domain/           # WebhookEndpoint, WebhookEvent, WebhookDelivery, WebhookAttempt
│   │   │   │   └── infrastructure/   # HttpClient delivery adapter, Exponential backoff poller, JPA repos
│   │   │   ├── simulation/
│   │   │   │   ├── api/              # Pricing simulation & comparison controller
│   │   │   │   ├── application/      # HistoricalSimulationService, PlanComparisonService
│   │   │   │   ├── domain/           # SimulationReport, PlanComparisonDiff
│   │   │   │   └── infrastructure/   # Read-only query adapters
│   │   │   ├── reporting/
│   │   │   │   ├── api/              # Reporting REST endpoints & Thymeleaf MVC portal/admin controllers (Phase 12)
│   │   │   │   ├── application/      # RevenueReportingService, UsageAnalyticsService, DunningReportingService
│   │   │   │   ├── domain/           # Report projection models
│   │   │   │   └── infrastructure/   # Read-optimized SQL/JdbcClient projection queries
│   │   │   └── shared/
│   │   │       ├── api/              # ProblemDetailAdvice, PagedResponse, CorrelationFilter, OpenAPI config
│   │   │       ├── application/      # OutboxDispatcher, AuditLogService, ClockProvider
│   │   │       ├── domain/           # Money, CurrencyCode, CurrentActor, RoleName, DomainException, UuidV7Generator
│   │   │       └── infrastructure/   # OutboxEvent entity/repo, AuditLog entity/repo, Jackson/Redis/Actuator base config
│   │   └── resources/
│   │       ├── application.yaml
│   │       ├── application-local.yaml
│   │       ├── application-docker.yaml
│   │       ├── db/migration/         # Flyway versioned SQL migrations (V1__...)
│   │       ├── templates/            # Thymeleaf views (Phase 12)
│   │       └── static/               # CSS/JS/Chart.js assets (Phase 12)
│   └── test/
│       └── java/com/meterflow/
│           ├── ModularityTests.java  # Spring Modulith & ArchUnit architecture verification
│           └── ...                   # Unit (*Test.java) & Testcontainers (*IT.java) per module
├── docs/                             # Phase 0–14 engineering & architecture documentation
├── scripts/                          # Quality gates, k6 load runner, 1M accuracy verifier
├── docker/                           # PostgreSQL init / observability helper configs
├── .github/workflows/                # CI pipeline
├── pom.xml
├── Dockerfile
├── compose.yaml
├── .env.example
├── .gitignore
└── README.md
```

### Layer Responsibilities (Consistent Across All Modules)
- **`api`**: Spring MVC REST controllers (`@RestController`), request/response DTOs with Bean Validation annotations, public module service interfaces, and published domain event records. Only `api` types (annotated or exported via Spring Modulith `@NamedInterface`) are visible to other modules.
- **`application`**: Transactional orchestration (`@Service`, `@Transactional`), authorization guard enforcement, use-case coordination, and `@ApplicationModuleListener` event handlers. Never contains HTTP status codes or raw SQL.
- **`domain`**: Pure Java entities, value objects (`Money`), state machines, domain invariants, pricing strategies, and repository port interfaces. Kept free of Spring Web, HTTP, or external transport dependencies.
- **`infrastructure`**: Spring Data JPA / JDBC implementations, Redis cache adapters, Spring Batch `ItemReader`/`ItemWriter`/partitioners, HTTP clients, and scheduled pollers. Strictly package-private or internal to the module.
