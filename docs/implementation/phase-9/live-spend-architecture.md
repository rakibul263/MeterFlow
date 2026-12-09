# Live Spend & Customer Portal Architecture (Phase 9)

## 1. Module Design & Dependency Boundaries

Phase 9 implements live spend monitoring, budget configuration, and durable threshold alerting inside **`com.meterflow.livespend`** ([package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/package-info.java)), while completing **`com.meterflow.notification`** ([package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/notification/package-info.java)) for deduplicated in-app notification delivery.

```mermaid
flowchart TB
    API["LiveSpend & Budget Controllers (livespend.api)"] --> APP["Calculation, Budget, Cache & Refresh Services (livespend.application)"]
    APP --> DOM["Thresholds, Freshness & Charge Aggregator (livespend.domain)"]
    APP --> PERS["PostgreSQL JPA & JDBC Stores (livespend.infrastructure.persistence)"]
    APP --> MET["metering::api (UsageAggregationQueryApi & MetricCatalogueApi)"]
    APP --> CAT["catalogue::api (PlanCatalogueQueryApi & PricingEngineApi.evaluateDryRun)"]
    APP --> SUB["subscription::api (SubscriptionQueryApi)"]
    APP --> INV["invoicing::api (TaxEstimationApi & InvoiceQueryApi)"]
    APP --> CRED["credits::api (CreditQueryApi)"]
    APP --> OUT["shared::api (OutboxWriter -> outbox_events)"]
    APP --> NOTIF["notification (BudgetThresholdReachedEvent -> @ApplicationModuleListener)"]
```

- **Acyclic 14-Module Architecture**: Verified continuously by [ModularityTests.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/ModularityTests.java) and [ArchitectureRulesTest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/ArchitectureRulesTest.java).
- **Minimal Read-Only Upstream Extensions**:
  - [SubscriptionQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/api/SubscriptionQueryApi.java): Added `findCustomerSubscriptions` and bounded `findSubscriptionsByStatuses`.
  - [TaxEstimationApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/api/TaxEstimationApi.java) & [TaxRuleChangedEvent.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/api/TaxRuleChangedEvent.java): Exposes Phase 7's exact [TaxCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/TaxCalculator.java) without code duplication.

---

## 2. Phase 12 Customer Portal UI Integration Contract

Per Phase 0 ([architecture-overview.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/architecture/architecture-overview.md) and [implementation-roadmap.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/planning/implementation-roadmap.md)), Thymeleaf `/ui/**`, `templates/`, and Chart.js assets are reserved for **Phase 12 — Admin and Customer UI** ([pom.xml](file:///Users/shuvo/Programming/Projects/MeterFlow/pom.xml) includes no Thymeleaf dependency in Phase 9). Phase 12 UI controllers (`com.meterflow.reporting`) will consume Phase 9 via `LiveSpendQueryApi` and `NotificationQueryApi` or the `/api/v1/customer/**` REST contract:

| UI Dashboard Widget | Backing Phase 9 Source | Rendered Fields |
|---|---|---|
| Current Estimate Banner & Disclaimer | `GET /api/v1/customer/spend/current` | `estimatedPreTaxAmount`, `estimatedTaxAmount`, `estimatedTotalBeforeCredits`, `eligibleCreditBalance`, `estimatedAmountDue`, `currency`, `billingPeriodStart`, `billingPeriodEnd`, `estimate=true`, `estimateDisclaimer`, `lastUpdatedAt`, `freshnessStatus` |
| Metric Usage Chart & Table | `GET /api/v1/customer/spend/breakdown` | `metrics[]` (`metricName`, `metricCode`, `unit`, `usageQuantity`, `freeAllowanceDeducted`, `billableQuantity`, `estimatedCharge`) |
| Budget Progress Bars & Threshold Badges | `GET /api/v1/customer/budgets/{id}/consumption` | `budgetLimit`, `budgetConsumed`, `remainingBudget`, `consumptionPercentage`, `thresholdStates[]` (`50`, `80`, `100`, `triggered`, `triggeredAt`) |
| Recent Alerts & In-App Bell | `GET /api/v1/customer/alerts` & `GET /api/v1/customer/notifications` | `triggeredAt`, `thresholdPercent`, `consumedAmount`, `status` (`UNREAD`/`READ`), `POST .../read` |
