# Invoice Line Calculation, Pricing Integration & Proration Consumption (Phase 7)

## 1. Zero-Reimplementation Phase 5 Integration

[SubscriptionPeriodBillingCoordinator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/SubscriptionPeriodBillingCoordinator.java) delegates all charge pricing math strictly to Phase 5 (`PricingEngineApi.calculateAndRecord`) without duplicating `PER_UNIT`, tier, package, seat, free allowance, or minimum commitment logic:

1. Loads the pinned `PUBLISHED` `PricingPlanVersionResponse` via `PlanCatalogueQueryApi.findPlanVersion(orgId, period.pricingPlanVersionId())`.
2. Ensures Phase 4 aggregations exist for `[periodStart, effectivePeriodEnd)` across every metric-bound component:
   - Uses `WindowGranularity.MONTHLY` when all free allowances match `MONTHLY` and pre-computed `MONTHLY` aggregations already exist.
   - Otherwise falls back cleanly to `WindowGranularity.CUSTOM` via `UsageAggregationQueryApi.findAggregation(...)` -> `UsageAggregationQueryApi.recomputeWindow(...)`, supporting mid-month billing anchors and zero-event metrics seamlessly.
3. Persists a linked `PricingCalculationTraceResponse` (`invoices.pricing_calculation_id`).

---

## 2. Line Type Mapping & Unit Price Discipline ([InvoiceDraftCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/InvoiceDraftCalculator.java))

| Source | `InvoiceLineType` | `unitPrice` Policy | Provenance Links Retained |
|---|---|---|---|
| `FLAT_FEE` component | `RECURRING_FEE` | `null` (no single unit rate) | `pricingComponentId`, `pricingPlanVersionId`, `pricingCalculationId`, `pricingCalculationLineId` |
| `PER_SEAT` component | `RECURRING_FEE` (`proratable=true`) / `USAGE_CHARGE` (`false`) | `seatPrice` | Same + `usageAggregationId`, `usageAggregationRevision` |
| `PER_UNIT` component | `USAGE_CHARGE` | `unitPrice` | Same + `usageAggregationId`, `usageAggregationRevision`, allowances |
| `GRADUATED_TIER` / `VOLUME_TIER` / `PACKAGE` | `USAGE_CHARGE` | `null` (banded/package prices live in metadata) | `tierAllocations` / `packageSize` / `packagesCharged` in `calculationMetadata` |
| Custom `ChargeCalculator` SPI component | `OTHER_CONFIGURED_CHARGE` | Component-supplied (`nullable`) | Full pricing trace payload |
| Plan minimum commitment top-up (`> 0`) | `OTHER_CONFIGURED_CHARGE` | `null` | `minimumCommitmentAmount`, `subtotalBeforeCommitment`, `commitmentTopUpAmount` |
| Phase 6 proration adjustment | `PRORATION_ADJUSTMENT` | `null` | `prorationAdjustmentId` (net signed credit or charge preserved verbatim) |

---

## 3. Exactly-Once Proration Consumption

Before constructing `InvoiceDraft`, the coordinator loads window prorations via `SubscriptionQueryApi.findProrationAdjustmentsInWindow(...)` and excludes any ID present in `invoice_proration_consumptions` (except IDs bound to the same `DRAFT` invoice being recalculated). PostgreSQL enforces `PRIMARY KEY (proration_adjustment_id)` on `invoice_proration_consumptions`, guaranteeing a Phase 6 proration adjustment is never billed twice even under concurrent batch restarts.
