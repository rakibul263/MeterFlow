# Design Patterns and Consolidated Architecture Decisions

This document verifies every software design pattern implemented in MeterFlow against concrete repository classes (no speculative pattern claims) and consolidates Architectural Decision Records **ADR-001 through ADR-006** alongside their Phase 1–12 refinements.

---

## Part 1 — Verified Design Pattern Matrix (Requirement C8)

| Pattern | Implemented Classes (`com.meterflow.*`) | Concrete Problem Solved | Quality / Functional Link |
|---|---|---|---|
| **Strategy** | [`ChargeCalculator`](../../src/main/java/com/meterflow/catalogue/api/ChargeCalculator.java), `FlatFeePricingStrategy`, `PerUnitPricingStrategy`, `GraduatedTierPricingStrategy`, `VolumeTierPricingStrategy`, `PackagePricingStrategy`, `PerSeatPricingStrategy`; `MetricAggregationStrategy` implementations; [`PaymentProvider`](../../src/main/java/com/meterflow/payments/api/PaymentProvider.java) + `MockPaymentProvider` | Isolates divergent charge calculation algorithms, usage aggregation semantics, and payment gateways so each rule can be added, tested, or swapped independently. | `FR2`, `FR3`, `FR8`, **`QA4`** |
| **Template Method** | [`AbstractChargeCalculator`](../../src/main/java/com/meterflow/catalogue/domain/AbstractChargeCalculator.java) | Centralizes non-negotiable financial invariants (currency alignment check, `FreeAllowance` deduction, `DECIMAL128` intermediates, single `HALF_EVEN` minor-unit rounding, trace emission) across strategies so subclasses only implement core unit/tier math. | `FR3`, **`QA1`**, `QA4` |
| **Registry / Factory** | [`ChargeCalculatorRegistry`](../../src/main/java/com/meterflow/catalogue/domain/ChargeCalculatorRegistry.java) | Spring injects `List<ChargeCalculator>` at startup, indexes by `chargeType`, and fails fast on duplicate keys—enabling zero-modification plugin addition of new charge types (`CustomPeakSurchargeStrategy` in `PricingExtensionAndContractTest`). | **`QA4`** |
| **Composite** | `PricingTreeNode`, `PlanChargeComposite`, `LeafChargeNode`, `MinimumCommitmentNode` (`com.meterflow.catalogue.domain`) | Evaluates nested pricing component lines and plan-level minimum commitment floors uniformly to build a hierarchical charge tree. | `FR3`, `QA5` |
| **Visitor** | `PricingCalculationVisitor`, `PricingBreakdownVisitor`, `ChargeExplanationVisitor` (`catalogue.domain`), `InvoiceTraceVisitor` (`invoicing.domain`) | Separates financial tree traversal (explanation formatting & trace extraction) from billing calculation entities without bloating domain models with serialization concerns. | **`QA5`**, `FR5` |
| **State** | `SubscriptionStateMachine` (`subscription.domain`), `InvoiceStateMachine` (`invoicing.domain`), `CreditAccountStateMachine`, `CreditNoteStateMachine`, `DisputeStateMachine` (`credits.domain`), `WebhookDeliveryStateMachine` (`webhook.domain`) | Enforces explicit valid transitions (e.g., blocking edits to `FINALIZED`/`VOIDED` invoices or closed credit accounts) cleanly in domain logic rather than scattered controller conditionals. | `FR4`, `FR5`, `FR6`, `FR9` |
| **Builder** | `ChargeCalculationContext.Builder`, `ChargeCalculationOutcome.Builder` (`catalogue.api`), `InvoiceDraft.Builder` (`invoicing.domain`) | Safely constructs rich immutable financial evaluation contexts, pricing outputs, and multi-line invoice drafts with explicit required-field validation. | `FR3`, `FR5`, `QA1` |
| **Adapter** | `AggregationUsageAdapter` (`catalogue.infrastructure`), `JdkWebhookDnsResolver` (`webhook.infrastructure`), `MockPaymentProvider` (`payments.infrastructure`) | Shields core `domain`/`application` logic from cross-module query DTO mappings (`metering -> catalogue`), JDK network lookups (mockable DNS rebinding testability), and simulated payment network behavior. | `FR3`, `FR8`, `FR9`, `C6` |
| **Observer (Transactional Events)** | Spring Modulith `@ApplicationModuleListener` in `BudgetThresholdNotificationListener`, `PaymentAndDunningNotificationListener`, webhook/dunning listeners backed by `event_publication` & `JdbcOutboxService` | Decouples billing/payment/threshold commits from downstream notification & webhook dispatch while guaranteeing at-least-once durable publication. | `FR7`, `FR8`, `FR9`, `QA2` |
| **Specification / Policy Guard** | `PricingConfigurationValidator` (`catalogue.domain`), `OrganizationPermissionPolicy` (`customer.application`), `WebhookUrlValidator` (`webhook.domain`) | Encapsulates complex multi-field invariants (contiguous monotonically non-overlapping tiers, org role ACL matrix, SSRF URL rules) in reusable pure validators. | `FR3`, `FR9`, `C3` |

> **Honesty Audit Note:** Phase 0 [`pattern-justification.md`](../patterns/pattern-justification.md) originally sketched hypothetical names (`SimulationDiffVisitor`, `CustomerLookupApi`, `DunningScheduler` as a separate State Machine). In the implemented repository, pricing simulation diffs are computed directly via `SimulationComparisonCalculator` and `PricingRuleExplainer`, cross-module customer/org validation flows via `OrganizationAccessApi`, and dunning orchestration lives in `DunningService` + `DunningRetryScheduler` + `SubscriptionDunningApi`. No unused pattern boilerplate exists.

---

## Part 2 — Consolidated Architecture Decision Records (ADR-001 to ADR-006)

### [ADR-001](../adr/ADR-001-modular-monolith.md) — Spring Modulith Modular Monolith
- **Decision:** Build MeterFlow as a single deployable Spring Boot modular monolith rather than distributed microservices.
- **Rationale:** Zero 2PC complexity across `invoice + ledger + outbox` ACID commits, `O(1)` in-JVM `PricingEngineApi` calls during 10k-customer batch runs, minimal RAM footprint (`< 3.3 GiB` total Docker budget on an 8 GB laptop), and strict compile/test isolation via `ModularityTests` + `ArchitectureRulesTest`.
- **Implementation Evolution (Phase 0 -> Phase 12):** Phase 0 anticipated `9` baseline packages; implementation matured into **`14` verified acyclic modules**, extracting dedicated modules for `credits` (Phase 8), `livespend` (Phase 9), `payments` (Phase 10), `webhook` (Phase 11), `simulation` (Phase 11), and `reporting` (Phase 12) while keeping zero module dependency cycles.

### [ADR-002](../adr/ADR-002-postgresql-source-of-truth.md) — PostgreSQL as Financial Source of Truth & Multi-Tenancy
- **Decision:** PostgreSQL 17 holds 100% of authoritative state (events, aggregations, immutable plan versions, ledger entries, invoices, outbox records, dunning retries, webhook delivery logs). Redis is strictly an acceleration/short-lived cache layer (`PT60S` TTL live spend, metric cache, auth rate-limiting windows).
- **Rationale:** Row-level unique constraints (`uq_usage_events_org_idempotency`, `uq_bta_dedup`, `uq_invoice_active_sub_period`) and PL/pgSQL immutability triggers (`V7`, `V8`) enforce correctness even when Redis is restarted or flushed.
- **Verified Status:** Reinforced by `Phase2IdentityAndTenantIT` through `Phase12UiAndReportingIT` against Testcontainers `postgres:17-alpine`.

### [ADR-003](../adr/ADR-003-transactional-outbox.md) — Transactional Outbox & Ingestion/Billing Decoupling
- **Decision:** High-throughput usage ingestion writes strictly to `usage_events` (via PostgreSQL `UNNEST ... ON CONFLICT DO NOTHING RETURNING`) and chunked `outbox_events` (`V3`), completely separated from billing runs and aggregation mutations.
- **Rationale:** Keeps ingestion transactions short, avoids GIN index write amplification on raw `properties` (`JSONB`), prevents lock contention against `invoices`/`usage_aggregations`, and claims async work via `SELECT ... FOR UPDATE SKIP LOCKED` in `UsageOutboxScheduler`.

### [ADR-004](../adr/ADR-004-money-and-precision.md) — Monetary Precision, Currency Isolation & Single-Point Rounding
- **Decision:** Represent all money via immutable `Money(BigDecimal, CurrencyCode)` (`BDT` or `USD`, scale `2`). Intermediate calculations run in `MathContext.DECIMAL128` (34 digits) and round once at output line/total boundaries using `RoundingMode.HALF_EVEN` (Banker's Rounding). `ArchitectureRulesTest` enforces zero `double`/`float` fields across all business modules.
- **Verified Status:** Enforced programmatically on every Maven `test` build via `ArchitectureRulesTest#noFloatingPointPrimitivesInBusinessPackages` and validated by `MoneyAndCurrencyTest`, `PricingStrategiesUnitTest`, `InvoicingDomainAndTaxTest`, and `LiveSpendServicesAndQa5ReconciliationTest` (`0.0000%` error).

### [ADR-005](../adr/ADR-005-spring-batch-restartability.md) — Spring Batch Chunked Partitioning & Restartability
- **Decision:** Implement billing runs (`BillingBatchConfiguration`) with `BillingRunPreparationTasklet` + `BillingPartitioner` (`8` partitions, `4` worker threads, chunk size `50`, skip limit `1000`) backed by PostgreSQL `BATCH_*` metadata and `billing_run_items`.
- **Rationale:** Bounds peak heap memory on an 8 GB laptop, isolates corrupt per-customer records (`FAILED` status without halting healthy partitions), and ensures crash-restarts never create duplicate invoices (`uq_invoice_active_sub_period`).

### [ADR-006](../adr/ADR-006-redis-live-spend.md) — Redis Caching Strategy & Live Spend Freshness
- **Decision:** Cache computed live spend snapshots (`LiveSpendCacheService`) in Redis with a **`PT60S` (60-second) TTL** (tightened cleanly from Phase 0's 120s/5m envelope to strictly satisfy `FR7` `<= 60 s` worst-case staleness alongside `LiveSpendRefreshWorker` `5s` sweeps) and persist deduplicated `50%`/`80%`/`100%` budget alerts in PostgreSQL (`budget_threshold_alerts` `uq_bta_dedup`).
- **Trade-off:** When Redis is disabled or flushed (`METERFLOW_REDIS_ENABLED=false` or cache eviction), `LiveSpendCalculationService` seamlessly recomputes authoritative estimates directly from PostgreSQL `usage_aggregations` without emitting duplicate budget notifications.
