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
 * Seat-based pricing charging configured active seats against Phase 4 aggregated seat metrics.
 */
@Component
public class PerSeatPricingStrategy extends AbstractChargeCalculator {

    @Override
    public String supportedChargeType() {
        return BuiltInChargeTypes.PER_SEAT;
    }

    @Override
    public void validateConfiguration(ChargeConfigurationSpec configuration, List<TierSpec> tiers) {
        if (configuration == null || configuration.seatPrice() == null) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "PER_SEAT requires a non-null seatPrice."
            );
        }
        if (configuration.seatPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "PER_SEAT seatPrice must be >= 0."
            );
        }
        if (tiers != null && !tiers.isEmpty()) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "PER_SEAT must not define pricing tiers."
            );
        }
    }

    @Override
    protected RawChargeComputation computeRawCharge(ChargeCalculationContext context, BigDecimal billableQuantity) {
        ChargeConfigurationSpec cfg = context.configuration();
        if (cfg.integerSeatsOnly() && hasFractionalPart(billableQuantity)) {
            throw new CatalogueException(
                    CatalogueErrorCode.QUANTITY_INVALID,
                    "PER_SEAT requires an integer number of seats when integerSeatsOnly=true, got: " + billableQuantity
            );
        }
        BigDecimal seatPrice = cfg.seatPrice();
        BigDecimal rawAmount = billableQuantity.multiply(seatPrice, Money.INTERMEDIATE_CONTEXT);
        return new RawChargeComputation(
                rawAmount,
                seatPrice,
                null,
                null,
                null,
                List.of(),
                billableQuantity.stripTrailingZeros().toPlainString() + " seats * " + seatPrice.toPlainString() + " " + context.currency(),
                Map.of("seatPrice", seatPrice, "integerSeatsOnly", cfg.integerSeatsOnly())
        );
    }

    private boolean hasFractionalPart(BigDecimal value) {
        return value.stripTrailingZeros().scale() > 0;
    }
}
