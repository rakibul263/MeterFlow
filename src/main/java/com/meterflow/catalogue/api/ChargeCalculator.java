package com.meterflow.catalogue.api;

import java.util.List;

/**
 * Open/Closed Strategy extension point (QA4) for pricing charge models.
 * New charge algorithms can register a Spring bean implementing this interface
 * without modifying any existing strategy or engine dispatch logic.
 */
public interface ChargeCalculator {

    String supportedChargeType();

    default void validateConfiguration(ChargeConfigurationSpec configuration, List<TierSpec> tiers) {
        // Optional extension hook for strategy-specific config validation.
    }

    ChargeCalculationOutcome calculate(ChargeCalculationContext context);
}
