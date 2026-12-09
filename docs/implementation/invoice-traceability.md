# Invoice Calculation Traceability & Single-Call Explanation (Phase 7)

## 1. End-to-End Trace Graph

`GET /api/v1/invoices/{invoiceId}/trace` resolves a single-request [InvoiceTraceResponse.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/api/InvoiceTraceResponse.java) linking:

```
Invoice -> InvoiceLine(s) -> PricingCalculationTraceResponse (Phase 5) -> UsageAggregationId & Revision (Phase 4) -> Applied TaxRule Snapshots (Phase 7)
```

- **Header**: Currency, billing window `[billingPeriodStart, billingPeriodEnd)`, rounding mode (`HALF_EVEN`), subtotal, discount total, tax total, grand total, finalization timestamps.
- **Lines (`InvoiceLineResponse`)**: Preserves `metricId`, `metricCode`, `pricingComponentId`, `pricingPlanVersionId`, `pricingCalculationId`, `pricingCalculationLineId`, `usageAggregationId`, `usageAggregationRevision`, `prorationAdjustmentId`, `quantity`, `freeAllowanceDeducted`, `billableQuantity`, `unitPrice` (strictly nullable when banded/flat/prorated), `grossAmount`, `netAmount`, and rich `calculationMetadata`.
- **Tax Snapshots (`InvoiceTaxLineResponse`)**: Preserves `taxRuleId`, `taxRuleCode`, `taxName`, `taxType`, `ratePercent`, `calculationMode`, `applicableCategory`, `taxableBasisAmount`, `taxAmount`, and `effectiveAtUsed`.
- **Pricing Breakdown (`PricingCalculationTraceResponse`)**: Retrieved via `PricingEngineApi.findCalculationTrace(organizationId, pricingCalculationId)` exposing component strategy keys, tier allocations, package rounding, free allowances, and minimum commitment calculations without exposing raw usage event payloads.

## 2. Builder + Visitor Trace Synthesis ([InvoiceTraceVisitor.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/InvoiceTraceVisitor.java))

[InvoiceTraceVisitor.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/InvoiceTraceVisitor.java) materializes a compact, self-contained summary JSONB snapshot (`invoices.calculation_trace`) during draft creation while retaining foreign keys to normalized `pricing_calculations`, `usage_aggregations`, `proration_adjustments`, and `tax_rules`.
