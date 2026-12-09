# Phase 11 — Historical Data Selection Rules

## Supported Selector Modes (`CreatePricingSimulationRequest`)
[PricingSimulationService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/simulation/application/PricingSimulationService.java) resolves historical billing windows deterministically across three validated precedence modes:

1. **Finalized Invoice Mode (`originalInvoiceId != null`)**:
   - Loads `InvoiceTraceResponse` via `InvoiceQueryApi.findInvoiceTrace`.
   - Rejects non-finalized (`DRAFT`, `VOIDED`) invoices with `409 INVOICE_NOT_FINALIZED`.
   - Verifies any optional `customerId`, `subscriptionId`, `subscriptionPeriodId`, `windowStart`, `windowEnd`, or `granularity` passed in the request matches the invoice baseline (`422 INVALID_HISTORICAL_WINDOW` on mismatch).
2. **Subscription Billing Period Mode (`subscriptionPeriodId != null`)**:
   - Loads `SubscriptionPeriodResponse` and `SubscriptionResponse`.
   - If `InvoiceQueryApi.findFinalizedInvoiceForPeriod` finds an already-finalized invoice, automatically upgrades to Invoice Mode so tax and trace comparison align exactly.
   - Otherwise uses `HISTORICAL_WINDOW_BASELINE` evaluated over `[periodStart, periodEnd)`.
3. **Customer Explicit Historical Window (`customerId` + `windowStart` + `windowEnd`)**:
   - Enforces half-open interval `windowEnd > windowStart` (`422 INVALID_HISTORICAL_WINDOW` otherwise).
   - Optionally binds `subscriptionId` baseline plan version if provided; otherwise defaults baseline comparison currency to `alternativeVersion.currency()`.

## Phase 4 Aggregation Resolution & Single-Revision Drift Disclosure
- For every non-`FLAT_FEE` component in `alternativeVersion` that references a metric, calls `UsageAggregationQueryApi.findAggregation(orgId, customerId, metricId, granularity, periodStart, periodEnd)`.
- Missing persisted Phase 4 data fails cleanly with `422 MISSING_HISTORICAL_AGGREGATION` and **never** triggers `recomputeWindow`.
- Phase 4 maintains a single row per window and increments `result_revision` on late arrivals. The simulator compares original invoice `usage_aggregation_revision` against current `result_revision`; any mismatch sets `revision_drift_detected = true` and records both revisions per metric inside `source_aggregation_revisions` and line explanations.
