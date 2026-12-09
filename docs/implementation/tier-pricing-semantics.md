# Tier Pricing Semantics: Graduated vs. Volume (Phase 5)

## 1. Contiguous Interval Model

Tier bands in [TierSpec.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/api/TierSpec.java) follow canonical contiguous half-open intervals `[lowerBound, upperBound)` matching MeterFlow's time-window model:

- First tier (`tierIndex = 1`) must start at `lowerBound = 0`.
- Each subsequent tier (`tierIndex = i + 1`) must have `lowerBound == previous.upperBound` (zero gaps and zero overlaps).
- Only the final tier may specify `upperBound = null` (open-ended upper tail `[lowerBound, ∞)`).
- Invalid tier order, non-zero start, overlaps, gaps, negative rates, or `upperBound <= lowerBound` are rejected at configuration time by [PricingConfigurationValidator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/PricingConfigurationValidator.java) (`422 INVALID_PRICING_CONFIGURATION`).

---

## 2. Graduated vs. Volume Comparison Example

Consider contiguous tiers:
- Tier 1: `[0, 1000)` @ `BDT 0.50`
- Tier 2: `[1000, 5000)` @ `BDT 0.30`
- Tier 3: `[5000, ∞)` @ `BDT 0.20`

For `billableQuantity = 6,000`:

### `GRADUATED_TIER` ([GraduatedTierPricingStrategy.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/GraduatedTierPricingStrategy.java))
- Tier 1 allocates `min(6000, 1000) - 0 = 1,000` × `0.50` = `500.00`
- Tier 2 allocates `min(6000, 5000) - 1000 = 4,000` × `0.30` = `1,200.00`
- Tier 3 allocates `6000 - 5000 = 1,000` × `0.20` = `200.00`
- **Total = `BDT 1,900.00`**

### `VOLUME_TIER` ([VolumeTierPricingStrategy.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/VolumeTierPricingStrategy.java))
- Evaluates Tier 1 (`[0, 1000)`): not matched (`allocatedQuantity = 0`, `selected = false`)
- Evaluates Tier 2 (`[1000, 5000)`): not matched (`allocatedQuantity = 0`, `selected = false`)
- Evaluates Tier 3 (`[5000, ∞)`): matched (`allocatedQuantity = 6,000`, `selected = true`)
- Multiplies **all** `6,000` units by `0.20`
- **Total = `BDT 1,200.00`**

Both strategies are implemented as separate Spring components and verified against identical inputs in [PricingStrategiesUnitTest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/PricingStrategiesUnitTest.java).
