# Pricing Strategy Extension Guide (QA4)

MeterFlow satisfies **QA4 (Pricing Agility)** through the Strategy + Template Method + Spring DI Registry design across [ChargeCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/api/ChargeCalculator.java) and [ChargeCalculatorRegistry.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/ChargeCalculatorRegistry.java).

## Adding a New Charge Strategy Without Modifying Existing Code

1. **Create a New Spring Component Implementing `ChargeCalculator`** (or extending [AbstractChargeCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/AbstractChargeCalculator.java) if inside `com.meterflow.catalogue.domain`):
   - Return a unique upper-snake-case identifier from `supportedChargeType()` (for example, `"PEAK_SURCHARGE"`).
   - Validate strategy parameters (including `configuration.customConfig()` keys or `unitPrice`) inside `validateConfiguration(...)`.
   - Compute raw unrounded intermediate charges using `MathContext.DECIMAL128`, apply single `HALF_EVEN` rounding via `Money.ofNonNegative(...)`, and return a full `ChargeCalculationOutcome`.
2. **Configure Plan Component JSON**:
   - Reference `"chargeType": "PEAK_SURCHARGE"` in `POST /api/v1/pricing-plans/{planId}/versions` along with scalar fields or arbitrary `configuration.customConfig` parameters persisted in `charge_configurations.config_json`.
3. **Zero Existing Edits**:
   - Spring injects all `ChargeCalculator` beans into `ChargeCalculatorRegistry`, indexing them at startup without touching any existing strategy class, enum, validator switch, or `PricingCalculationEngine`.

Verification is implemented in [PricingExtensionAndContractTest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/PricingExtensionAndContractTest.java) (`customChargeCalculatorRegistersThroughSpringDiWithoutEditingExistingStrategies`).
