package com.meterflow.catalogue.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable input context supplied to a {@link ChargeCalculator} strategy.
 */
public record ChargeCalculationContext(
        UUID organizationId,
        UUID componentId,
        String componentName,
        String chargeType,
        CurrencyCode currency,
        PricingPeriod pricingPeriod,
        ChargeConfigurationSpec configuration,
        List<TierSpec> tiers,
        FreeAllowanceSpec freeAllowance,
        MinimumCommitmentSpec componentMinimumCommitment,
        ResolvedUsageInput usageInput
) {
    public ChargeCalculationContext {
        Objects.requireNonNull(organizationId, "organizationId is required");
        Objects.requireNonNull(componentId, "componentId is required");
        Objects.requireNonNull(chargeType, "chargeType is required");
        Objects.requireNonNull(currency, "currency is required");
        Objects.requireNonNull(pricingPeriod, "pricingPeriod is required");
        Objects.requireNonNull(configuration, "configuration is required");
        tiers = tiers == null ? List.of() : List.copyOf(tiers);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private UUID organizationId;
        private UUID componentId;
        private String componentName;
        private String chargeType;
        private CurrencyCode currency;
        private PricingPeriod pricingPeriod;
        private ChargeConfigurationSpec configuration;
        private List<TierSpec> tiers = List.of();
        private FreeAllowanceSpec freeAllowance;
        private MinimumCommitmentSpec componentMinimumCommitment;
        private ResolvedUsageInput usageInput;

        public Builder organizationId(UUID organizationId) {
            this.organizationId = organizationId;
            return this;
        }

        public Builder componentId(UUID componentId) {
            this.componentId = componentId;
            return this;
        }

        public Builder componentName(String componentName) {
            this.componentName = componentName;
            return this;
        }

        public Builder chargeType(String chargeType) {
            this.chargeType = chargeType;
            return this;
        }

        public Builder currency(CurrencyCode currency) {
            this.currency = currency;
            return this;
        }

        public Builder pricingPeriod(PricingPeriod pricingPeriod) {
            this.pricingPeriod = pricingPeriod;
            return this;
        }

        public Builder configuration(ChargeConfigurationSpec configuration) {
            this.configuration = configuration;
            return this;
        }

        public Builder tiers(List<TierSpec> tiers) {
            this.tiers = tiers == null ? List.of() : tiers;
            return this;
        }

        public Builder freeAllowance(FreeAllowanceSpec freeAllowance) {
            this.freeAllowance = freeAllowance;
            return this;
        }

        public Builder componentMinimumCommitment(MinimumCommitmentSpec componentMinimumCommitment) {
            this.componentMinimumCommitment = componentMinimumCommitment;
            return this;
        }

        public Builder usageInput(ResolvedUsageInput usageInput) {
            this.usageInput = usageInput;
            return this;
        }

        public ChargeCalculationContext build() {
            return new ChargeCalculationContext(
                    organizationId,
                    componentId,
                    componentName,
                    chargeType,
                    currency,
                    pricingPeriod,
                    configuration,
                    tiers,
                    freeAllowance,
                    componentMinimumCommitment,
                    usageInput
            );
        }
    }
}
