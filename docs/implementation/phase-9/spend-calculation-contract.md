# Live Spend Calculation & QA5 Parity Contract (Phase 9)

## 1. Authoritative Upstream Reuse ([LiveSpendCalculationExecutor.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/application/LiveSpendCalculationExecutor.java))

Phase 9 performs **zero independent reimplementation** of aggregation, pricing tiers, proration, or tax formulas:

1. **Subscription & Period Boundaries**: Resolves `(organizationId, customerId, subscriptionId)` and its `OPEN` UTC half-open window `[periodStart, periodEnd)` via `SubscriptionQueryApi`.
2. **Aggregations**: Mirrors Phase 7 [SubscriptionPeriodBillingCoordinator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/SubscriptionPeriodBillingCoordinator.java): selects aligned `WindowGranularity.MONTHLY` buckets where all metric components match UTC calendar boundaries, and invokes `UsageAggregationQueryApi.recomputeWindow(...)` (`CUSTOM` or missing-metric zero rows) otherwise.
3. **Stateless Pricing Evaluation**: Invokes `PricingEngineApi.evaluateDryRun(orgId, request, false)` on the subscription's pinned `pricingPlanVersionId`, exercising all `6` strategies (`FLAT_FEE`, `PER_UNIT`, `GRADUATED_TIER`, `VOLUME_TIER`, `PACKAGE`, `PER_SEAT`), `FreeAllowanceSpec`, component & plan `MinimumCommitmentSpec`, `MathContext.DECIMAL128` intermediates, and single-point `RoundingMode.HALF_EVEN` scale-2 rounding without creating rows in `pricing_calculations`.
4. **Mid-Cycle Prorations**: Includes unbilled `ProrationAdjustmentResponse` items inside `[periodStart, effectiveEnd]` from Phase 6.
5. **Effective-Dated Tax**: Calls `TaxEstimationApi.estimateTax(...)` ([TaxEstimationService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/TaxEstimationService.java)) delegating directly to Phase 7's [TaxCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/TaxCalculator.java). When conflicting or ambiguous tax rules prevent clean determination (`INVALID_TAX_CONFIGURATION`), `taxDetermined` is set to `false` and `estimatedTaxAmount` defaults to `0.00` with `taxDeterminationNote`.
6. **Eligible Credit Balance**: Sums active `CreditAccountResponse.availableBalanceAmount` in matching subscription currency from Phase 8 `CreditQueryApi`, reporting `estimatedCreditOffset = min(eligibleCreditBalance, max(0, estimatedTotalBeforeCredits))` and `estimatedAmountDue = estimatedTotalBeforeCredits - estimatedCreditOffset`.

---

## 2. Estimate vs Finalized Invoice Semantics & QA5 Formula

- Every response explicitly sets `estimate = true` and embeds `estimateDisclaimer` clarifying that estimates are non-binding, exclude un-ingested events, may shift due to `<= 72h` late events, mid-cycle plan changes, credits, or tax updates, and never mutate finalized invoices (`invoices`).
- **QA5 Comparability Definition**: Compare `LiveSpendEstimateResponse.estimatedTotalBeforeCredits` (recurring + usage + package + minimum commitment top-up + proration + tax before wallet credit offset) against Phase 7 `InvoiceTotals.grandTotal()` for identical event sets and billing periods:

$$\text{deviationPercentage} = \frac{\left|\text{estimatedTotalBeforeCredits} - \text{invoiceGrandTotal}\right|}{\text{invoiceGrandTotal}} \times 100$$

When `invoiceGrandTotal == 0`, deviation is `0.0000%` if `estimatedTotalBeforeCredits == 0`.
