package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeCalculator;
import com.meterflow.catalogue.api.FreeAllowanceSpec;
import com.meterflow.catalogue.api.MinimumCommitmentScope;
import com.meterflow.catalogue.api.MinimumCommitmentSpec;
import com.meterflow.catalogue.api.TierSpec;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.CurrencyMismatchException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Specification validator enforcing tier continuity, currency consistency,
 * commitment scoping, allowance bounds, and Open/Closed strategy contract checks.
 */
@Component
public class PricingConfigurationValidator {

    private static final Set<String> METERED_BUILT_IN_TYPES = Set.of(
            BuiltInChargeTypes.PER_UNIT,
            BuiltInChargeTypes.GRADUATED_TIER,
            BuiltInChargeTypes.VOLUME_TIER,
            BuiltInChargeTypes.PACKAGE,
            BuiltInChargeTypes.PER_SEAT
    );

    private final ChargeCalculatorRegistry registry;

    public PricingConfigurationValidator(ChargeCalculatorRegistry registry) {
        this.registry = registry;
    }

    public void validateVersionConfiguration(PricingPlanVersionModel version, boolean requireAtLeastOneComponent) {
        if (requireAtLeastOneComponent && version.components().isEmpty()) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "Pricing plan version must define at least one pricing component before publishing."
            );
        }

        if (version.planMinimumCommitment() != null) {
            validateCommitment(version.planMinimumCommitment(), MinimumCommitmentScope.PLAN_LEVEL, version.currency());
        }

        Set<Integer> sortOrders = new HashSet<>();
        for (PricingComponentModel component : version.components()) {
            if (component.sortOrder() < 0 || !sortOrders.add(component.sortOrder())) {
                throw new CatalogueException(
                        CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                        "Component sortOrder values must be non-negative and unique within a plan version."
                );
            }
            validateComponent(component, version.currency());
        }
    }

    public void validateComponent(PricingComponentModel component, CurrencyCode planCurrency) {
        if (component.configuration().currency() != planCurrency) {
            throw new CurrencyMismatchException(planCurrency, component.configuration().currency());
        }
        String normalizedType = ChargeCalculatorRegistry.normalizeKey(component.chargeType());
        ChargeCalculator calculator = registry.getCalculator(normalizedType);

        if (BuiltInChargeTypes.FLAT_FEE.equals(normalizedType)) {
            if (component.metricId() != null) {
                throw new CatalogueException(
                        CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                        "FLAT_FEE component '" + component.displayName() + "' must not bind a metricId."
                );
            }
            if (component.freeAllowance() != null) {
                throw new CatalogueException(
                        CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                        "FLAT_FEE component '" + component.displayName() + "' cannot configure a freeAllowance."
                );
            }
        } else if (METERED_BUILT_IN_TYPES.contains(normalizedType)
                && component.metricId() == null
                && (component.metricCode() == null || component.metricCode().isBlank())) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "Charge type " + normalizedType + " requires a valid billable metric reference."
            );
        }

        if (component.freeAllowance() != null) {
            validateFreeAllowance(component.freeAllowance());
        }
        if (component.minimumCommitment() != null) {
            validateCommitment(component.minimumCommitment(), MinimumCommitmentScope.COMPONENT_LEVEL, planCurrency);
        }

        calculator.validateConfiguration(component.configuration(), component.tiers());
    }

    private void validateFreeAllowance(FreeAllowanceSpec allowance) {
        if (allowance.allowanceQuantity() == null || allowance.allowanceQuantity().compareTo(BigDecimal.ZERO) < 0) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "freeAllowance allowanceQuantity must be >= 0."
            );
        }
        if (allowance.windowGranularity() == null) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "freeAllowance windowGranularity must be explicitly configured."
            );
        }
    }

    private void validateCommitment(
            MinimumCommitmentSpec commitment,
            MinimumCommitmentScope expectedScope,
            CurrencyCode planCurrency
    ) {
        if (commitment.scope() != expectedScope) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "Expected minimum commitment scope " + expectedScope + " but got " + commitment.scope() + "."
            );
        }
        if (commitment.currency() != planCurrency) {
            throw new CurrencyMismatchException(planCurrency, commitment.currency());
        }
        if (commitment.minimumAmount() == null || commitment.minimumAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "Minimum commitment amount must be >= 0."
            );
        }
    }

    public static void validateContiguousTiers(List<TierSpec> tiers) {
        if (tiers == null || tiers.isEmpty()) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "Tiered charge strategy requires at least one tier definition."
            );
        }
        List<TierSpec> ordered = tiers.stream()
                .sorted(Comparator.comparingInt(TierSpec::tierIndex))
                .toList();

        Set<Integer> seenIndices = new HashSet<>();
        for (int i = 0; i < ordered.size(); i++) {
            TierSpec tier = ordered.get(i);
            if (tier.tierIndex() < 1 || !seenIndices.add(tier.tierIndex())) {
                throw new CatalogueException(
                        CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                        "tierIndex values must be positive and unique: " + tier.tierIndex()
                );
            }
            if (tier.lowerBound() == null || tier.lowerBound().compareTo(BigDecimal.ZERO) < 0) {
                throw new CatalogueException(
                        CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                        "Tier lowerBound must be >= 0."
                );
            }
            if (tier.unitPrice() == null || tier.unitPrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new CatalogueException(
                        CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                        "Tier unitPrice must be >= 0."
                );
            }
            if (tier.flatFee() != null && tier.flatFee().compareTo(BigDecimal.ZERO) < 0) {
                throw new CatalogueException(
                        CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                        "Tier flatFee must be >= 0."
                );
            }
            if (tier.upperBound() != null && tier.upperBound().compareTo(tier.lowerBound()) <= 0) {
                throw new CatalogueException(
                        CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                        "Tier upperBound must be strictly greater than lowerBound at tierIndex=" + tier.tierIndex()
                );
            }
            boolean isLast = i == ordered.size() - 1;
            if (!isLast && tier.upperBound() == null) {
                throw new CatalogueException(
                        CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                        "Only the final tier may have an open-ended (null) upperBound."
                );
            }
            if (i == 0 && tier.lowerBound().compareTo(BigDecimal.ZERO) != 0) {
                throw new CatalogueException(
                        CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                        "First tier lowerBound must start at 0, got " + tier.lowerBound()
                );
            }
            if (i > 0) {
                TierSpec prev = ordered.get(i - 1);
                int cmp = tier.lowerBound().compareTo(prev.upperBound());
                if (cmp < 0) {
                    throw new CatalogueException(
                            CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                            "Overlapping tier bounds between tierIndex=" + prev.tierIndex()
                                    + " (upper=" + prev.upperBound() + ") and tierIndex=" + tier.tierIndex()
                                    + " (lower=" + tier.lowerBound() + ")."
                    );
                }
                if (cmp > 0) {
                    throw new CatalogueException(
                            CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                            "Gap in tier bounds between tierIndex=" + prev.tierIndex()
                                    + " (upper=" + prev.upperBound() + ") and tierIndex=" + tier.tierIndex()
                                    + " (lower=" + tier.lowerBound() + ")."
                    );
                }
            }
        }
    }
}
