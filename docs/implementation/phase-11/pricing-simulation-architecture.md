# Phase 11 — Pricing Plan Simulator Architecture

## Module Boundary (`com.meterflow.simulation`)
Configured in [package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/simulation/package-info.java):
- **Allowed Dependencies**: `shared::{api, domain, exception}`, `customer::api`, `catalogue::api`, `metering::api`, `subscription::api`, `invoicing::api`.
- **Forbidden Dependencies**: `credits`, `livespend`, `payments`, `webhook`, `notification`, `identity`, `reporting` (verified by `ModularityTests` and `ArchitectureRulesTest`).

## Strictly Read-Only Integration Design

```mermaid
flowchart TB
    ADM["Admin Caller (BILLING_MANAGE)"] --> CTL["PricingSimulationController (/api/v1/admin/pricing-simulations)"]
    CTL --> SVC["PricingSimulationService"]
    SVC -->|Read Finalized Invoice & Trace| INV["InvoiceQueryApi"]
    SVC -->|Read Candidate Version| CAT["PlanCatalogueQueryApi"]
    SVC -->|Read Usage Aggregations| MET["UsageAggregationQueryApi (NO recomputeWindow)"]
    SVC -->|Evaluate Candidate Dry-Run| ENG["PricingEngineApi.evaluateDryRun(false)"]
    SVC -->|Read Tax Estimate| TAX["TaxEstimationApi"]
    SVC -->|Persist Simulation Audit| DB["pricing_simulations & pricing_simulation_lines"]
```

## Immutable Safety Guarantees
1. Never writes to `invoices`, `invoice_lines`, `invoice_tax_lines`, `subscriptions`, `subscription_periods`, `pricing_calculations`, or `usage_aggregations`.
2. Calls **only** `PricingEngineApi.evaluateDryRun(orgId, calcRequest, allowDraft)` — never `calculateAndRecord`.
3. Never calls `UsageAggregationQueryApi.recomputeWindow` — requires pre-computed persisted Phase 4 data (`422 MISSING_HISTORICAL_AGGREGATION` otherwise).
4. Enforces `Candidate` immutability (`PUBLISHED` or `ARCHIVED` required when `allowDraftAlternativeVersions=false`) and matching currency (`BDT`/`USD`).
5. Rerun (`POST /{simulationId}/rerun`) always inserts a **new** `pricing_simulations` child record linking `parent_simulation_id` while leaving historical simulations untouched.
