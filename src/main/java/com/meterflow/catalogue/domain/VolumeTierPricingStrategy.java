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
 * Volume tier pricing: selects a single tier matching total billable usage and applies
 * that tier's rate across ALL billable units.
 */
@Component
public class VolumeTierPricingStrategy extends AbstractChargeCalculator {

    @Override
    public String supportedChargeType() {
        return BuiltInChargeTypes.VOLUME_TIER;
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

        TierSpec matchedTier = selectTier(orderedTiers, billableQuantity);
        BigDecimal preRoundingTotal = BigDecimal.ZERO;
        List<TierAllocationTrace> traces = new ArrayList<>(orderedTiers.size());

        for (TierSpec tier : orderedTiers) {
            boolean isSelected = tier.tierIndex() == matchedTier.tierIndex();
            BigDecimal allocated = isSelected ? billableQuantity : BigDecimal.ZERO;
            BigDecimal tierAmount = BigDecimal.ZERO;
            if (isSelected && billableQuantity.compareTo(BigDecimal.ZERO) > 0) {
                tierAmount = billableQuantity.multiply(tier.unitPrice(), Money.INTERMEDIATE_CONTEXT);
                if (tier.flatFee() != null && tier.flatFee().compareTo(BigDecimal.ZERO) > 0) {
                    tierAmount = tierAmount.add(tier.flatFee(), Money.INTERMEDIATE_CONTEXT);
                }
                preRoundingTotal = tierAmount;
            }
            traces.add(new TierAllocationTrace(
                    tier.tierIndex(),
                    tier.lowerBound(),
                    tier.upperBound(),
                    tier.unitPrice(),
                    tier.flatFee() != null ? tier.flatFee() : BigDecimal.ZERO,
                    allocated,
                    tierAmount,
                    isSelected
            ));
        }

        return new RawChargeComputation(
                preRoundingTotal,
                matchedTier.unitPrice(),
                null,
                null,
                null,
                traces,
                "volume tier #" + matchedTier.tierIndex() + " -> " + billableQuantity.toPlainString()
                        + " * " + matchedTier.unitPrice().toPlainString() + " " + context.currency(),
                Map.of(
                        "tierMode", "VOLUME",
                        "selectedTierIndex", matchedTier.tierIndex(),
                        "selectedUnitPrice", matchedTier.unitPrice()
                )
        );
    }

    private TierSpec selectTier(List<TierSpec> orderedTiers, BigDecimal billableQuantity) {
        for (TierSpec tier : orderedTiers) {
            boolean geLower = billableQuantity.compareTo(tier.lowerBound()) >= 0;
            boolean ltUpper = tier.upperBound() == null || billableQuantity.compareTo(tier.upperBound()) < 0;
            if (geLower && ltUpper) {
                return tier;
            }
        }
        throw new CatalogueException(
                CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                "No volume tier matched billable quantity " + billableQuantity + "."
        );
    }
}
