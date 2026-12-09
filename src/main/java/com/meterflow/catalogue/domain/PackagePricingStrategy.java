package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeCalculationContext;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.PackageRoundingPolicy;
import com.meterflow.catalogue.api.TierSpec;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

/**
 * Package pricing strategy charging fixed blocks of {@code packageSize} units using
 * explicit {@link PackageRoundingPolicy} (CEILING, FLOOR, or EXACT_PRORATION).
 */
@Component
public class PackagePricingStrategy extends AbstractChargeCalculator {

    @Override
    public String supportedChargeType() {
        return BuiltInChargeTypes.PACKAGE;
    }

    @Override
    public void validateConfiguration(ChargeConfigurationSpec configuration, List<TierSpec> tiers) {
        if (configuration == null
                || configuration.packageSize() == null
                || configuration.packagePrice() == null
                || configuration.packageRoundingPolicy() == null) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "PACKAGE requires packageSize, packagePrice, and explicit packageRoundingPolicy."
            );
        }
        if (configuration.packageSize().compareTo(BigDecimal.ZERO) <= 0) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "PACKAGE packageSize must be strictly > 0."
            );
        }
        if (configuration.packagePrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "PACKAGE packagePrice must be >= 0."
            );
        }
        if (tiers != null && !tiers.isEmpty()) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "PACKAGE must not define pricing tiers."
            );
        }
    }

    @Override
    protected RawChargeComputation computeRawCharge(ChargeCalculationContext context, BigDecimal billableQuantity) {
        ChargeConfigurationSpec cfg = context.configuration();
        BigDecimal packageSize = cfg.packageSize();
        BigDecimal packagePrice = cfg.packagePrice();
        PackageRoundingPolicy policy = cfg.packageRoundingPolicy();

        BigDecimal packagesCharged = computePackagesCount(billableQuantity, packageSize, policy);
        BigDecimal rawAmount = packagesCharged.multiply(packagePrice, Money.INTERMEDIATE_CONTEXT);

        return new RawChargeComputation(
                rawAmount,
                null,
                packageSize,
                policy,
                packagesCharged,
                List.of(),
                "packages(" + policy + "): (" + billableQuantity.toPlainString() + " / " + packageSize.toPlainString()
                        + ") -> " + packagesCharged.toPlainString() + " * " + packagePrice.toPlainString() + " " + context.currency(),
                Map.of(
                        "packageSize", packageSize,
                        "packagePrice", packagePrice,
                        "packageRoundingPolicy", policy.name(),
                        "packagesCharged", packagesCharged
                )
        );
    }

    private BigDecimal computePackagesCount(
            BigDecimal billableQuantity,
            BigDecimal packageSize,
            PackageRoundingPolicy policy
    ) {
        if (billableQuantity.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;
        }
        return switch (policy) {
            case CEILING -> billableQuantity.divide(packageSize, 0, RoundingMode.CEILING);
            case FLOOR -> billableQuantity.divide(packageSize, 0, RoundingMode.FLOOR);
            case EXACT_PRORATION -> billableQuantity.divide(packageSize, Money.INTERMEDIATE_CONTEXT);
        };
    }
}
