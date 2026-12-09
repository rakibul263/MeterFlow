package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeCalculationContext;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.TierSpec;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Fixed monetary charge independent of usage quantity (e.g., monthly platform fee).
 */
@Component
public class FlatFeePricingStrategy extends AbstractChargeCalculator {

    @Override
    public String supportedChargeType() {
        return BuiltInChargeTypes.FLAT_FEE;
    }

    @Override
    protected boolean requiresUsageInput() {
        return false;
    }

    @Override
    public void validateConfiguration(ChargeConfigurationSpec configuration, List<TierSpec> tiers) {
        if (configuration == null || configuration.flatAmount() == null) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "FLAT_FEE requires a non-null flatAmount."
            );
        }
        if (configuration.flatAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "FLAT_FEE flatAmount must be >= 0."
            );
        }
        if (tiers != null && !tiers.isEmpty()) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "FLAT_FEE must not define pricing tiers."
            );
        }
    }

    @Override
    protected RawChargeComputation computeRawCharge(ChargeCalculationContext context, BigDecimal billableQuantity) {
        BigDecimal flatAmount = context.configuration().flatAmount();
        return new RawChargeComputation(
                flatAmount,
                null,
                null,
                null,
                null,
                List.of(),
                "flatAmount=" + flatAmount.toPlainString() + " " + context.currency(),
                Map.of("flatAmount", flatAmount)
        );
    }
}
