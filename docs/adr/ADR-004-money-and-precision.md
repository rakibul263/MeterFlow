# ADR-004: Money Value Object and Financial Precision

- **Status**: Accepted (Design finalized; verified via unit tests in Phase 1/5 and 1M-event reconciliation in Phase 13)
- **Date**: 2026-12-08
- **Related Requirements**: FR3, FR5, FR6, QA1, QA5

## Context
MeterFlow calculates charges across fractional unit rates (e.g., `$0.000250` per request), graduated/volume tiers, package round-ups, time-based prorations, VAT/tax rates, and credit applications in `BDT` and `USD`, requiring financial accuracy **to the last paisa/cent (`0.01`)** across 1,000,000 usage events.

## Problem
Using primitive `double`/`float` types introduces binary floating-point rounding drift, while scattering raw `BigDecimal` arithmetic across services risks inconsistent scales, accidental cross-currency additions, and cumulative multi-step rounding errors.

## Options Considered
1. **Integer Minor Units (`long` paisa/cents)**: Store everything as integer cents/paisa.
   - *Rejected*: Cannot naturally represent sub-paisa per-unit rates (`0.000250`) or fractional quantities (`1.3375 GB-hours`) without ad-hoc scaling multipliers scattered through every calculator.
2. **Unconstrained `BigDecimal` Fields Across Entities**:
   - *Rejected*: Error-prone (developers forget `Currency` checks or apply arbitrary `RoundingMode.HALF_UP` at intermediate steps).
3. **Immutable `Money` Value Object + High-Precision `DECIMAL128` Intermediates + Single-Point `HALF_EVEN` Rounding**:

## Decision
Standardize all monetary domain math around an immutable **`Money(BigDecimal amount, CurrencyCode currency)`** value object in `com.meterflow.shared.domain`:
- Intermediate calculations inside `ChargeCalculator`, `ProrationCalculator`, and `TaxCalculator` execute in `BigDecimal` with **`MathContext.DECIMAL128`** (34 digits) and **no intermediate rounding**.
- Rounding happens **once** when finalizing a `ChargeResult`, proration line, tax calculation, or `Invoice` total, normalizing to scale `2` (for both `BDT` and `USD`) using **`RoundingMode.HALF_EVEN`**.
- PostgreSQL persists totals as `NUMERIC(19,4)`, unit prices as `NUMERIC(19,6)`, quantities as `NUMERIC(24,6)`, and tax percentages as `NUMERIC(7,4)`.

## Reasons
- Eliminates floating-point drift completely (`ArchUnit` rule blocks `double`/`float` in financial packages).
- Currency mismatch safety (`add`/`subtract`/`compareTo` fail fast if `BDT != USD`).
- `HALF_EVEN` minimizes cumulative bias across high-volume line calculations while preserving exact reconciliation (`subtotal == SUM(line_amounts)`, `grossTotal == subtotal + taxAmount`).

## Consequences
- **Positive**: Deterministic reproducible math across Billing Runs, Live Spend estimates, Simulations, and Independent Reference Recomputation.
- **Negative**: Slightly higher verbosity than primitives and strict discipline required when persisting/deserializing `Money` embeddables in JPA.

## Trade-offs
- Trades minor object allocation and BigDecimal CPU cost (negligible relative to DB I/O on 10k invoices) for 100% financial exactness and zero silent rounding drift.

## Risks
- *Premature rounding inside custom extensions*: An instructor-provided or future `ChargeCalculator` might manually round mid-calculation.
  - *Mitigation*: `AbstractChargeCalculator` template method handles final rounding into `Money` and records unrounded trace values for audit.

## Validation Plan
- Unit tests covering `HALF_EVEN` boundary ties (`.005`, `.015`, `.025`), sub-paisa micro-rates, currency mismatch errors, and proration invariance.
- Phase 13 QA1 1,000,000-event independent reference calculator comparison asserting `0.00` variance.

## Measured Evidence Required (Future Phases)
- 100% unit test coverage on `Money` and `AbstractChargeCalculator` (Phase 1 & 5).
- Phase 13 QA1 reconciliation log showing `0` paisa/cent discrepancy across all generated invoices.
