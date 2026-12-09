# Subscription Management Architecture & Design (Phase 6)

## 1. Domain Boundary & Spring Modulith Integration

Phase 6 implements the **Subscription Management Engine** strictly within the existing designated Spring Modulith module **`com.meterflow.subscription`** (`SubscriptionManagement`, configured in [package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/package-info.java)).

### Dependency Boundaries

- **Permitted Module Dependencies**: `shared::api`, `shared::domain` (added cleanly in Phase 6 so `Money` & `CurrencyCode` participate directly in pure domain proration calculations), `shared::exception`, `customer::api` (`OrganizationAccessApi`), `catalogue::api` (`PlanCatalogueQueryApi`), `metering::api` (`BillingPeriodBoundaryProvider`), and `payments::api`.
- **Zero-Cycle Alignment**: `catalogue`, `customer`, `metering`, and `shared` never depend on `subscription`. Phase 3's [NoOpBillingPeriodBoundaryProvider.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/NoOpBillingPeriodBoundaryProvider.java) uses `@ConditionalOnMissingBean(BillingPeriodBoundaryProvider.class)`, allowing [SubscriptionPeriodBoundaryProvider.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/application/SubscriptionPeriodBoundaryProvider.java) to supply real closed period end timestamps cleanly at runtime while preserving test overrides in Phase 3/4 tests.
- **Pure Domain Isolation**: `com.meterflow.subscription.domain` (`BillingPeriodCalculator`, `ProrationCalculator`, `SubscriptionStateMachine`, `BillingCycleAnchor`, `SubscriptionPeriodWindow`) has zero dependencies on Spring Web, Servlet APIs, JPA, Spring Data, or `subscription.infrastructure` / `subscription.application`, enforced continuously by [ArchitectureRulesTest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/ArchitectureRulesTest.java) and [ModularityTests.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/ModularityTests.java).

```mermaid
flowchart TB
    CTRL["SubscriptionController (api)"]
    SVC["SubscriptionManagementService (application)"]
    SCHED["SubscriptionLifecycleScheduler & BatchProcessor"]
    EXEC["SingleSubscriptionLifecycleExecutor (REQUIRES_NEW + SKIP LOCKED)"]
    SM["SubscriptionStateMachine (domain)"]
    BPC["BillingPeriodCalculator (domain)"]
    PROR["ProrationCalculator (domain)"]
    IDEM["JdbcCommandIdempotencyService (shared)"]
    PLAN["catalogue::api (PlanCatalogueQueryApi)"]
    ORG["customer::api (OrganizationAccessApi)"]
    BOUNDARY["SubscriptionPeriodBoundaryProvider -> metering::api"]
    REPOS["JPA Repositories (V6__init_subscription_management.sql)"]

    CTRL --> SVC
    SVC --> IDEM
    SVC --> ORG
    SVC --> PLAN
    SVC --> SM
    SVC --> BPC
    SVC --> PROR
    SVC --> REPOS
    SCHED --> EXEC
    EXEC --> SVC
    BOUNDARY --> REPOS
```

---

## 2. Persistence Schema (`V6__init_subscription_management.sql`)

All Phase 6 tables reside in [V6__init_subscription_management.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V6__init_subscription_management.sql):

| Table | Purpose & Key Guarantees |
|---|---|
| `idempotency_records` | Shared command idempotency registry (`UQ(scope_type, scope_id, idempotency_key)`), SHA-256 request digest & cached `JSONB` response replay |
| `trial_configurations` | Per-organization default trial policies pinned by `pricing_plan_version_id` (`UQ(organization_id, pricing_plan_version_id)`, `trial_days > 0`) |
| `subscriptions` | Authoritative subscription aggregate with FK `fk_sub_plan_ver` to `pricing_plan_versions`, `@Version` optimistic lock, `usage_eligible`, calendar `anchor_day` (`1..31`), trial & cancellation state, and partial unique index `uq_sub_active_org_cust_plan` preventing concurrent non-terminal duplicates per `(organization_id, customer_id, pricing_plan_id)` |
| `subscription_periods` | Contiguous UTC `[period_start, period_end)` windows with 72h `grace_ends_at`, `period_index`, `OPEN | CLOSED_IN_GRACE | FINALIZED` status |
| `subscription_changes` | Immediate (`APPLIED`) & end-of-period (`PENDING | APPLIED | CANCELLED | SUPERSEDED`) upgrade/downgrade/seat/migration log |
| `proration_adjustments` | Immutable scale-2 `HALF_EVEN` adjustments linked `1:1` (`uq_proration_change`) to immediate changes with complete `trace_payload` JSONB |
| `subscription_history` | Append-only audit log of every transition, plan/seat change, proration calculation, and failed operation (`REQUIRES_NEW`) |

---

## 3. Plan Version Pinning & Phase 5 Invariants

- Subscriptions bind to an immutable **`PUBLISHED`** `pricing_plan_version_id` via `PlanCatalogueQueryApi` inside `SubscriptionManagementService`. Parent plan `ARCHIVED` or `DRAFT`/`ARCHIVED` versions are rejected with `422 PLAN_VERSION_NOT_ELIGIBLE`.
- Mutating a `PUBLISHED` plan version in `catalogue` remains blocked (`409`), so existing subscribers keep their contracted pricing rules until explicitly upgraded, downgraded, or migrated to a newer `PUBLISHED` version.
- Mixed-currency mismatches (`expectedCurrency` vs plan currency or plan change currency divergence) throw `CurrencyMismatchException` (`422 CURRENCY_MISMATCH`). Cross-billing-cycle changes (`MONTHLY <-> ANNUAL`) are rejected cleanly with `422 UNSUPPORTED_BILLING_CYCLE`.
- Out-of-scope features (invoices, invoice line generation, tax/VAT rules, payment retries, dunning automation, credit ledgers, webhooks, live spend estimation, and simulation UI) remain deferred to Phases 7–12.
