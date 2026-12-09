# Late-Event Financial Adjustment Strategy (Phase 8)

## 1. End-to-End 72-Hour Late-Event Financial Workflow ([LateEventAdjustmentService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/application/LateEventAdjustmentService.java))

Phase 3 and Phase 4 classify usage events arriving `<= 72 hours` past closed period boundaries (`LATE_WITHIN_GRACE` -> `LATE_ADJUSTMENT`), update `usage_aggregations` (`aggregation_revisions`), and exclude `> 72 hours` (`EXPIRED_BEYOND_GRACE`) events. When an updated window overlaps an already-`FINALIZED` invoice:

1. **Lookup Finalized Invoice**: Resolves `InvoiceTraceResponse` via [InvoiceQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/api/InvoiceQueryApi.java) (`findFinalizedInvoiceForPeriod` / `findFinalizedInvoicesForCustomerInWindow`).
2. **Historical Window Recomputation**: Invokes `UsageAggregationQueryApi.recomputeWindow(...)` using the original billing window `[billingPeriodStart, billingPeriodEnd)` and original granularity (`MONTHLY` or `CUSTOM`) without reading raw `usage_events` inside `credits`.
3. **Historical Pricing Version Recalculation**: Evaluates `PricingEngineApi.calculateAndRecord(...)` strictly against **`invoice.pricingPlanVersionId()`** (never the customer's later migrated plan version).
4. **Historical Tax & Signed Delta ([LateEventDeltaCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/domain/LateEventDeltaCalculator.java))**: Compares recalculated vs original usage/commitment subtotal, applies original frozen `InvoiceTaxLineResponse` rates (`EXCLUSIVE`/`INCLUSIVE`), and records `late_event_adjustments` (`DEBIT`, `CREDIT`, or `ZERO`).
5. **Idempotency & Settlement**: `uq_late_adj_invoice_sig (original_invoice_id, aggregation_revision_signature)` prevents duplicate adjustment creation. Settling a `CREDIT` adjustment issues a `CreditNote` without modifying the original invoice; settling a `DEBIT` adjustment marks it `QUEUED_FOR_NEXT_INVOICE` (or `SETTLED`).
