package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeCalculationContext;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.TierSpec;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Linear per-unit charge: billableQuantity * unitPrice using DECIMAL128 precision.
 */
@Component
public class PerUnitPricingStrategy extends AbstractChargeCalculator {

    @Override
    public String supportedChargeType() {
        return BuiltInChargeTypes.PER_UNIT;
    }

    @Override
    public void validateConfiguration(ChargeConfigurationSpec configuration, List<TierSpec> tiers) {
        if (configuration == null || configuration.unitPrice() == null) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "PER_UNIT requires a non-null unitPrice."
            );
        }
        if (configuration.unitPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "PER_UNIT unitPrice must be >= 0."
            );
        }
        if (tiers != null && !tiers.isEmpty()) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "PER_UNIT must not define pricing tiers."
            );
        }
    }

    @Override
    protected RawChargeComputation computeRawCharge(ChargeCalculationContext context, BigDecimal billableQuantity) {
        BigDecimal unitPrice = context.configuration().unitPrice();
        BigDecimal rawAmount = billableQuantity.multiply(unitPrice, Money.INTERMEDIATE_CONTEXT);
        return new RawChargeComputation(
                rawAmount,
                unitPrice,
                null,
                null,
                null,
                List.of(),
                billableQuantity.toPlainString() + " * " + unitPrice.toPlainString() + " " + context.currency(),
                Map.of("unitPrice", unitPrice)
        );
    }
}
