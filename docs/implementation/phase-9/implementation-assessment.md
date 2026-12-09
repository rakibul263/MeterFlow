# MeterFlow — Phase 9 Implementation Assessment

## 1. Purpose & Inspection Summary

Before implementing **Phase 9 — Live Spend and Customer Portal**, the existing MeterFlow codebase (Phases 0–8), `pom.xml`, Flyway migrations `V1`–`V8`, Spring Modulith boundaries (`13` active modules), and Phase 0 design documents ([ADR-003](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/adr/ADR-003-transactional-outbox.md), [ADR-006](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/adr/ADR-006-redis-live-spend.md), [functional-requirements.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/requirements/functional-requirements.md), [quality-attributes.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/requirements/quality-attributes.md), [api-contract.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/api/api-contract.md), [implementation-roadmap.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/planning/implementation-roadmap.md), and [architecture-overview.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/architecture/architecture-overview.md)) were inspected in full.

---

## 2. Existing Components to Reuse

| Phase / Module | Inspected Existing Component | Planned Phase 9 Reuse |
|---|---|---|
| **Shared (`shared`)** | [Money.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/domain/Money.java), [CurrencyCode.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/domain/CurrencyCode.java), [ClockProvider.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/api/ClockProvider.java), [OutboxWriter.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/api/OutboxWriter.java), [AuditRecorder.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/api/AuditRecorder.java), [PagedResponse.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/api/PagedResponse.java), [RedisCacheConfig.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/config/RedisCacheConfig.java) | Decimal precision (`DECIMAL128` + `HALF_EVEN`), UTC clock, transactional outbox (`outbox_events`), audit logs, RFC 9457 Problem Details, and fail-open `StringRedisTemplate` pattern |
| **Customer (`customer`)** | [OrganizationAccessApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/customer/api/OrganizationAccessApi.java), [OrganizationPermissionPolicy.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/customer/api/OrganizationPermissionPolicy.java) | Multi-tenant RBAC (`ORG_READ` for reads/refresh, `BILLING_MANAGE` for budget mutations), server-side `X-Organization-Id` / membership resolution |
| **Identity (`identity`)** | [AuthRateLimiter.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/identity/application/AuthRateLimiter.java), JWT stateless filter chain | Redis Lua script fixed-window rate-limiting pattern with fail-open degradation for `POST /api/v1/customer/spend/refresh` |
| **Metering (`metering`)** | [UsageAggregationQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/UsageAggregationQueryApi.java), [MetricCatalogueApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/MetricCatalogueApi.java), [UsageAggregatedEvent.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/UsageAggregatedEvent.java) | Read aggregated quantities (`MONTHLY`/`CUSTOM`), resolve metric `name` and `unit`, trigger live-spend cache invalidation + dirty marking on usage updates |
| **Pricing (`catalogue`)** | [PricingEngineApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/api/PricingEngineApi.java), [PlanCatalogueQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/api/PlanCatalogueQueryApi.java) | `evaluateDryRun(...)` performs zero-persistence, exact Phase 5 strategy/tier/allowance/package/minimum-commitment calculation and line traces |
| **Subscription (`subscription`)** | [SubscriptionQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/api/SubscriptionQueryApi.java), `SubscriptionCreated/Changed/PeriodClosed` & `TrialConverted/Expired` events | Active/trialing subscription lookup, current period boundaries (`[periodStart, periodEnd)` UTC), mid-period proration adjustments, and instant cache invalidation |
| **Invoicing (`invoicing`)** | [TaxCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/TaxCalculator.java), [InvoiceDraftCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/InvoiceDraftCalculator.java), [InvoiceQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/api/InvoiceQueryApi.java) | Exact `EXCLUSIVE` / `INCLUSIVE` tax rules & past finalized invoice lookups |
| **Credits (`credits`)** | [CreditQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/api/CreditQueryApi.java) & credit lifecycle events | Customer available credit balance in subscription currency & event-driven estimate invalidation |

---

## 3. Required Integrations & Minimum Module Extensions

1. **Read-Only Customer Subscription Query Extension (`subscription::api`)**:
   - Currently [SubscriptionQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/api/SubscriptionQueryApi.java) looks up a subscription only by `subscriptionId` or closed billable periods.
   - Add read-only methods `findCustomerSubscriptions(...)` and bounded `findSubscriptionsForLiveSpendBatch(...)` so live spend and background refresh operate purely through `subscription::api`.
2. **Read-Only Tax Estimation SPI (`invoicing::api`)**:
   - Currently [TaxCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/TaxCalculator.java) and [TaxRuleJpaRepository.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/infrastructure/persistence/TaxRuleJpaRepository.java) are internal to `invoicing`.
   - Export read-only `TaxEstimationApi` (`invoicing::api`) delegates directly to Phase 7's `TaxCalculator` and `TaxRuleJpaRepository`, avoiding any duplicate tax formula inside Phase 9 and cleanly surfacing `taxDetermined = false` when no unambiguous tax configuration applies. Also emit a lightweight `TaxRuleChangedEvent` on rule creation/update so cached estimates invalidate cleanly.
3. **Notification Listener & Persistence (`notification`)**:
   - `com.meterflow.notification` currently contains only `package-info.java` descriptors.
   - Implement in-app notification persistence (`notifications` table with `UNIQUE (organization_id, source_event_id, channel)`) consuming `BudgetThresholdReachedEvent` (`livespend::api`) via `@ApplicationModuleListener`, plus read/mark-read customer notification APIs. External email/SMS/webhook dispatch remains excluded per Phase 9 scope boundaries.

---

## 4. Architectural Conflict Resolution & Phase 0 Clarifications

1. **Module Placement (`com.meterflow.livespend` vs Phase 0 `invoicing`/`customer` Sketch)**:
   - *Conflict*: Phase 0 placed `LiveSpendEstimator` in `invoicing` and `CustomerBudget` in `customer`. However, Phase 7 established `invoicing -> payments::api`, Phase 8 placed `credits` above `invoicing::api` (`credits -> invoicing::api`), and `subscription` depends on `customer::api`.
   - *Resolution*: Creating **`com.meterflow.livespend`** (14th module) sitting cleanly above `{shared, customer, metering, catalogue, subscription, invoicing, credits}` and having `notification` depend on `livespend::api` keeps the entire `14`-module Spring Modulith dependency graph 100% acyclic while honoring all Phase 5 pricing, Phase 7 tax, and Phase 8 credit balances.
2. **Customer Portal UI Scope (API-First vs Thymeleaf)**:
   - *Inspection Result*: [pom.xml](file:///Users/shuvo/Programming/Projects/MeterFlow/pom.xml) contains no Thymeleaf dependency and `src/main/resources/` contains no `templates/` or `static/` directories. Both [architecture-overview.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/architecture/architecture-overview.md) and [implementation-roadmap.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/planning/implementation-roadmap.md) explicitly defer Thymeleaf UI (`/ui/**`, `templates/`, `static/`, Chart.js) to **Phase 12 — Admin and Customer UI**.
   - *Decision*: Per Prompt Section 12 & Section 18, Phase 9 implements the complete API-first service/cache/budget/alert/notification layer and documents the exact Phase 12 Customer Portal UI integration contract in `docs/implementation/phase-9/live-spend-architecture.md` and `api-documentation.md`, without prematurely building Phase 12 Thymeleaf views.
3. **Budget Scope & Consumption Definition**:
   - *Decision*: Support three consistent scopes (`CUSTOMER`, `SUBSCRIPTION`, `METRIC`) in `customer_budgets` using pre-tax accrued spend (`estimatedPreTaxAmount` for subscription/customer budgets, or metric line charge total for metric budgets) evaluated against the active billing period (`BILLING_PERIOD`, keyed by `SUB:{subscriptionPeriodId}`) or UTC calendar month (`MONTHLY`, keyed by `CAL:{YYYY-MM}`), with default thresholds `[50, 80, 100]` and custom ascending integer threshold percentages supported.
4. **Open-Period `MONTHLY` vs `CUSTOM` Aggregation Handling + Recursion Safety**:
   - *Conflict Discovered*: Phase 4 `IncrementalAggregationService` increments `DAILY` and `MONTHLY` buckets, not `CUSTOM` (e.g. mid-month anchored subscriptions) and creates no row until the first matching event arrives, whereas `PricingCalculationService.evaluateDryRun` throws `USAGE_AGGREGATION_NOT_FOUND` if a metric-backed component has no row. Additionally, `AggregationTransactionalExecutor.recomputeWindow` emits `UsageAggregatedEvent`.
   - *Resolution*: Match Phase 7 `SubscriptionPeriodBillingCoordinator`'s window selection (`MONTHLY` if period equals UTC month and all metric aggregations exist, else `recomputeWindow` for missing metrics or non-month `CUSTOM` windows). In `livespend`'s `@ApplicationModuleListener` on `UsageAggregatedEvent`, ignore `WindowGranularity.CUSTOM` events and zero-event initial builds (`eventCount == 0 && resultRevision <= 1`) so open-period estimation never causes recursive `recomputeWindow` loops.
5. **Redis Cache TTL Alignment (`PT60S`)**:
   - [ADR-006](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/adr/ADR-006-redis-live-spend.md) initially mentioned `TTL = 120s`, whereas Phase 9 requires cached results not older than `60 seconds` under normal operation. Phase 9 sets `meterflow.livespend.cache-ttl = PT60S`, `meterflow.livespend.max-stale-age = PT60S`, immediate post-commit eviction on domain events, and bounded background refresh (`fixedDelay = 5000 ms`, batch size `50`).

---

## 5. Missing Capabilities & Environment Blockers

- **Missing Runtime Capabilities (To Build in Phase 9)**:
  - `customer_budgets`, `spend_estimates`, `budget_threshold_alerts`, `notifications` schemas (`V9`).
  - `LiveSpendCalculationService`, Redis read-through cache with stampede lock + PostgreSQL fallback, bounded `LiveSpendRefreshWorker`, rate-limited manual `/refresh`, budget CRUD + threshold alert deduplication engine, and notification listener/APIs.
  - Independent QA5 accuracy reconciliation IT, Redis outage & `< 60 s` freshness IT, and k6 load test script (`scripts/performance/live-spend-load.js`).
- **Observed Host Environment Blockers for Container / k6 Execution**:
  - `df -h` reports `/dev/disk3s5` at `100%` capacity (`862Mi` free), host `/usr/local/bin/docker ps` previously hung `>10 s`, and `k6` is not installed on the host (`which k6` -> not found). All Phase 9 unit, WebMvc slice, service, ArchUnit, Spring Modulith, and JVM QA5/concurrency/freshness tests will run directly via Maven Surefire (`mvn test`), while Testcontainers (`*IT`) and k6 load tests will be implemented, compiled cleanly, and explicitly verified as runnable once Docker/k6/host disk space are healthy.
