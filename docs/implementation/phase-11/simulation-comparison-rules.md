# Phase 11 — Simulation Comparison & Explainability Rules

## Pure Monetary Precision (`SimulationComparisonCalculator.java`)
All totals use `Money` (`CurrencyCode` `BDT`/`USD`, scale `4`, `RoundingMode.HALF_EVEN`) and `MathContext.DECIMAL128` for division — zero floating-point arithmetic.

### 1. Comparable Baseline Normalization (`SimulationComparisonBasis`)
- `TAX_INCLUSIVE_COMPARABLE`: Used when invoice baseline has zero mid-cycle proration adjustments, zero invoice-level discounts, zero `INCLUSIVE` tax lines, and non-zero comparable tax rules determined via `TaxEstimationApi`. Compares `(usage + recurring + tax)`.
- `PRE_TAX_PRICING_ENGINE_EQUIVALENT`: Automatic normalization whenever mid-cycle `PRORATION_ADJUSTMENT` lines (`original_proration_excluded` preserved separately), discounts, `INCLUSIVE` tax rules exist, `includeTaxComparison=false`, or both baseline and alternative have zero tax. Compares pre-tax `(usage + recurring)` subtotals honestly.
- `HISTORICAL_WINDOW_BASELINE`: Used for billing periods/windows prior to invoice finalization (`originalInvoiceGrandTotal = null`).

### 2. Zero-Denominator & Delta Semantics
- `differenceAmount = simulatedTotalComparable - originalComparableTotal` (negative = savings under alternative plan).
- `differencePercentage = (differenceAmount * 100) / originalComparableTotal` rounded to scale `4` (`HALF_EVEN`).
- If `originalComparableTotal == 0` and `differenceAmount == 0`, returns `0.0000`.
- If `originalComparableTotal == 0` and `differenceAmount != 0`, returns `null` rather than dividing by zero or inventing `Infinity`.

## Line Bucketing & Explainability (`PricingRuleExplainer`)
Lines reconcile identically to subtotals (`sum(line.originalAmount) == originalComparableSubtotal` and `sum(line.alternativeAmount) == simulatedComparableSubtotal`), grouped cleanly by:
- `METRIC:<metricId>` / `METRIC_CODE:<code>`
- `RECURRING:<COMPONENT_NAME>`
- `COMMITMENT:PLAN_MINIMUM` (plan-level minimum commitment top-up)

Each line states charge model changes (`PER_UNIT` -> `GRADUATED_TIER`), free allowance shifts, tier counts, package/commitment rules, new metrics introduced/removed, and Phase 4 revision drift warnings, while `explanation_summary.primaryDrivers` highlights the top 5 drivers by absolute delta.
