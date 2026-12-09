package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeCalculationContext;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.TierAllocationTrace;
import com.meterflow.catalogue.api.TierSpec;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Graduated tier pricing: each contiguous [lowerBound, upperBound) tier's rate
 * applies strictly to the portion of billable usage falling inside that band.
 */
@Component
public class GraduatedTierPricingStrategy extends AbstractChargeCalculator {

    @Override
    public String supportedChargeType() {
        return BuiltInChargeTypes.GRADUATED_TIER;
    }

    @Override
    public void validateConfiguration(ChargeConfigurationSpec configuration, List<TierSpec> tiers) {
        PricingConfigurationValidator.validateContiguousTiers(tiers);
    }

    @Override
    protected RawChargeComputation computeRawCharge(ChargeCalculationContext context, BigDecimal billableQuantity) {
        List<TierSpec> orderedTiers = context.tiers().stream()
                .sorted(Comparator.comparingInt(TierSpec::tierIndex))
                .toList();

        BigDecimal total = BigDecimal.ZERO;
        List<TierAllocationTrace> traces = new ArrayList<>(orderedTiers.size());

        for (TierSpec tier : orderedTiers) {
            BigDecimal allocated = BigDecimal.ZERO;
            BigDecimal tierAmount = BigDecimal.ZERO;
            if (billableQuantity.compareTo(tier.lowerBound()) > 0) {
                BigDecimal capped = tier.upperBound() == null
                        ? billableQuantity
                        : billableQuantity.min(tier.upperBound());
                allocated = capped.subtract(tier.lowerBound(), Money.INTERMEDIATE_CONTEXT).max(BigDecimal.ZERO);
                if (allocated.compareTo(BigDecimal.ZERO) > 0) {
                    tierAmount = allocated.multiply(tier.unitPrice(), Money.INTERMEDIATE_CONTEXT);
                    if (tier.flatFee() != null && tier.flatFee().compareTo(BigDecimal.ZERO) > 0) {
                        tierAmount = tierAmount.add(tier.flatFee(), Money.INTERMEDIATE_CONTEXT);
                    }
                    total = total.add(tierAmount, Money.INTERMEDIATE_CONTEXT);
                }
            }
            traces.add(new TierAllocationTrace(
                    tier.tierIndex(),
                    tier.lowerBound(),
                    tier.upperBound(),
                    tier.unitPrice(),
                    tier.flatFee() != null ? tier.flatFee() : BigDecimal.ZERO,
                    allocated,
                    tierAmount,
                    allocated.compareTo(BigDecimal.ZERO) > 0
            ));
        }

        return new RawChargeComputation(
                total,
                null,
                null,
                null,
                null,
                traces,
                "graduated(" + orderedTiers.size() + " tiers) across billableQuantity=" + billableQuantity.toPlainString(),
                Map.of("tierMode", "GRADUATED", "tierCount", orderedTiers.size())
        );
    }
}
