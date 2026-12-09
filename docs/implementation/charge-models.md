# Charge Models, Allowances, and Commitments (Phase 5)

Implemented in `com.meterflow.catalogue.domain` via [AbstractChargeCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/AbstractChargeCalculator.java) and registered automatically in [ChargeCalculatorRegistry.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/ChargeCalculatorRegistry.java).

## 1. Built-In Charge Strategies

| Charge Type | Implementation | Formula & Semantics | Trace Output Fields |
|---|---|---|---|
| `FLAT_FEE` | [FlatFeePricingStrategy.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/FlatFeePricingStrategy.java) | Fixed `flatAmount >= 0` independent of usage (`0` usage produces exact `flatAmount`). Rejects metric bindings or free allowances. | `flatAmount`, `preRoundingAmount`, `finalAmount`, `currency` |
| `PER_UNIT` | [PerUnitPricingStrategy.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/PerUnitPricingStrategy.java) | `billableQuantity * unitPrice` using `MathContext.DECIMAL128`; supports integer and decimal quantities and sub-cent unit prices. | `originalQuantity`, `billableQuantity`, `appliedUnitPrice`, `preRoundingAmount`, `finalAmount` |
| `GRADUATED_TIER` | [GraduatedTierPricingStrategy.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/GraduatedTierPricingStrategy.java) | Slices usage across contiguous `[lowerBound, upperBound)` bands and sums each band's contribution before single line-level `HALF_EVEN` rounding. | Per-tier `tierAllocations[]` (`allocatedQuantity`, `tierAmount`) |
| `VOLUME_TIER` | [VolumeTierPricingStrategy.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/VolumeTierPricingStrategy.java) | Selects the single tier matching total `billableQuantity` and multiplies ALL billable units by that tier's `unitPrice`. | All evaluated `tierAllocations[]` with winning `selected = true` flag |
| `PACKAGE` | [PackagePricingStrategy.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/PackagePricingStrategy.java) | Divides `billableQuantity / packageSize` (`packageSize > 0`) per mandatory explicit [PackageRoundingPolicy.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/api/PackageRoundingPolicy.java): `CEILING`, `FLOOR`, or `EXACT_PRORATION`. | `packageSize`, `packageRoundingPolicy`, `packagesCharged` |
| `PER_SEAT` | [PerSeatPricingStrategy.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/PerSeatPricingStrategy.java) | Charges `billableSeats * seatPrice` over validated Phase 4 aggregated seat count; rejects fractional seats (`422 QUANTITY_INVALID`) when `integerSeatsOnly = true`. | `billableQuantity`, `appliedUnitPrice`, `integerSeatsOnly` |

---

## 2. Package Rounding Policies (`PACKAGE`)

Given `billableQuantity = 2,500`, `packageSize = 1,000`, `packagePrice = BDT 100.00`:

- **`CEILING`**: `ceil(2500 / 1000) = 3` packages → `BDT 300.00`
- **`FLOOR`**: `floor(2500 / 1000) = 2` packages → `BDT 200.00`
- **`EXACT_PRORATION`**: `(2500 / 1000) = 2.5` packages → `2.5 × 100 = BDT 250.00`

Zero billable usage returns `0` packages (`0.00`) across all policies. Policy must never be omitted (`422 INVALID_PRICING_CONFIGURATION`).

---

## 3. Free Allowances

Configured via [FreeAllowanceSpec.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/api/FreeAllowanceSpec.java):

- **Window Binding**: Explicitly declares `windowGranularity` (`HOURLY`, `DAILY`, `MONTHLY`, `CUSTOM`). Applying a monthly allowance inside a `DAILY` window calculation fails with `422 AGGREGATION_CONTRACT_MISMATCH`, preventing double-application across days.
- **Order of Operations**: Deducted **once** inside `AbstractChargeCalculator` **before** strategy execution and tier allocation:
  $$\text{consumedAllowance} = \min(\text{rawQuantity},\ \text{allowanceQuantity}), \quad \text{billableQuantity} = \max(0,\ \text{rawQuantity} - \text{consumedAllowance})$$

---

## 4. Minimum Monetary Commitments

Configured via [MinimumCommitmentSpec.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/api/MinimumCommitmentSpec.java):

- Distinct from usage quantities: compares monetary charges against configured `minimumAmount` in plan currency.
- **`COMPONENT_LEVEL`**: Applied to an individual component's rounded amount before plan subtotaling (`topUp = max(0, minAmount - componentAmount)`).
- **`PLAN_LEVEL`**: Enforced once across `subtotalBeforeCommitment = SUM(component.finalAmount)` inside [MinimumCommitmentNode.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/MinimumCommitmentNode.java) (never applied per tier or per metric separately).
- Final total strictly satisfies: `finalTotalAmount == subtotalBeforeCommitment + commitmentTopUpAmount`.
