# Money Value Object & Financial Precision (Phase 5)

Implemented in accordance with [ADR-004](../adr/ADR-004-money-and-precision.md) and [Financial Data Model](../database/financial-data-model.md).

## 1. Domain Value Objects (`com.meterflow.shared.domain`)

- **[CurrencyCode.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/domain/CurrencyCode.java)**: Strictly supports `BDT` (`scale = 2`, paisa) and `USD` (`scale = 2`, cent). Unsupported currency codes throw `UnsupportedCurrencyException` (`422 UNSUPPORTED_CURRENCY`).
- **[Money.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/domain/Money.java)**:
  - Immutable wrapper holding `BigDecimal amount` and `CurrencyCode currency`.
  - Normalizes signed zero (`-0.00`) to `0.00` at minor scale `2`.
  - Rejects cross-currency arithmetic (`add`, `subtract`, `max`, `compareTo`) with [CurrencyMismatchException.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/domain/CurrencyMismatchException.java) (`422 CURRENCY_MISMATCH`).
  - Zero foreign exchange conversion is permitted.
- **No Binary Floating-Point Arithmetic**: Verified globally outside `com.meterflow.shared..` by [ArchitectureRulesTest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/ArchitectureRulesTest.java).

---

## 2. Intermediate Precision & Rounding Policy

1. **Intermediate Computations (`MathContext.DECIMAL128`)**: Multiplications across micro unit rates (e.g., `$0.000250`), exact package proration ratios, and graduated tier slice accumulations remain unrounded at `DECIMAL128` (34 digits) throughout strategy evaluation.
2. **Single-Point Line Rounding (`RoundingMode.HALF_EVEN`)**: Rounding occurs **once** when `AbstractChargeCalculator` converts `preRoundingAmount` into component `Money` (scale `2`).
3. **Trace Parity**: Both `pre_rounding_amount` (`NUMERIC(24,10)`) and `final_amount` (`NUMERIC(19,4)`) are persisted in `pricing_calculation_lines` so any rounding delta is explicitly auditable.
4. **Plan Subtotal & Commitment Addition**: Adding already-rounded component `Money` amounts guarantees `subtotalBeforeCommitment == SUM(line.finalAmount)` and `finalTotalAmount == subtotalBeforeCommitment + commitmentTopUpAmount` to exact `0.01`.
