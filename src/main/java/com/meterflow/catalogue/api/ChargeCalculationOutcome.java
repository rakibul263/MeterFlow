package com.meterflow.catalogue.api;

import com.meterflow.shared.domain.Money;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Full explainable result returned by a {@link ChargeCalculator} execution.
 */
public record ChargeCalculationOutcome(
        UUID componentId,
        String componentName,
        String chargeType,
        UUID metricId,
        String metricCode,
        UUID aggregationId,
        Long aggregationRevision,
        BigDecimal originalQuantity,
        BigDecimal freeAllowanceQuantity,
        BigDecimal consumedAllowanceQuantity,
        BigDecimal billableQuantity,
        BigDecimal appliedUnitPrice,
        BigDecimal packageSize,
        PackageRoundingPolicy packageRoundingPolicy,
        BigDecimal packagesCharged,
        List<TierAllocationTrace> tierAllocations,
        BigDecimal minimumCommitmentAmount,
        BigDecimal commitmentTopUpAmount,
        BigDecimal preRoundingAmount,
        Money finalAmount,
        String roundingMode,
        String formulaSummary,
        Map<String, Object> extraDetails
) {
    public ChargeCalculationOutcome {
        tierAllocations = tierAllocations == null ? List.of() : List.copyOf(tierAllocations);
        extraDetails = extraDetails == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(extraDetails));
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private UUID componentId;
        private String componentName;
        private String chargeType;
        private UUID metricId;
        private String metricCode;
        private UUID aggregationId;
        private Long aggregationRevision;
        private BigDecimal originalQuantity = BigDecimal.ZERO;
        private BigDecimal freeAllowanceQuantity = BigDecimal.ZERO;
        private BigDecimal consumedAllowanceQuantity = BigDecimal.ZERO;
        private BigDecimal billableQuantity = BigDecimal.ZERO;
        private BigDecimal appliedUnitPrice;
        private BigDecimal packageSize;
        private PackageRoundingPolicy packageRoundingPolicy;
        private BigDecimal packagesCharged;
        private List<TierAllocationTrace> tierAllocations = List.of();
        private BigDecimal minimumCommitmentAmount;
        private BigDecimal commitmentTopUpAmount = BigDecimal.ZERO;
        private BigDecimal preRoundingAmount = BigDecimal.ZERO;
        private Money finalAmount;
        private String roundingMode = Money.ROUNDING_MODE.name();
        private String formulaSummary;
        private Map<String, Object> extraDetails = Map.of();

        public Builder componentId(UUID componentId) { this.componentId = componentId; return this; }
        public Builder componentName(String componentName) { this.componentName = componentName; return this; }
        public Builder chargeType(String chargeType) { this.chargeType = chargeType; return this; }
        public Builder metricId(UUID metricId) { this.metricId = metricId; return this; }
        public Builder metricCode(String metricCode) { this.metricCode = metricCode; return this; }
        public Builder aggregationId(UUID aggregationId) { this.aggregationId = aggregationId; return this; }
        public Builder aggregationRevision(Long aggregationRevision) { this.aggregationRevision = aggregationRevision; return this; }
        public Builder originalQuantity(BigDecimal originalQuantity) { this.originalQuantity = originalQuantity; return this; }
        public Builder freeAllowanceQuantity(BigDecimal freeAllowanceQuantity) { this.freeAllowanceQuantity = freeAllowanceQuantity; return this; }
        public Builder consumedAllowanceQuantity(BigDecimal consumedAllowanceQuantity) { this.consumedAllowanceQuantity = consumedAllowanceQuantity; return this; }
        public Builder billableQuantity(BigDecimal billableQuantity) { this.billableQuantity = billableQuantity; return this; }
        public Builder appliedUnitPrice(BigDecimal appliedUnitPrice) { this.appliedUnitPrice = appliedUnitPrice; return this; }
        public Builder packageSize(BigDecimal packageSize) { this.packageSize = packageSize; return this; }
        public Builder packageRoundingPolicy(PackageRoundingPolicy packageRoundingPolicy) { this.packageRoundingPolicy = packageRoundingPolicy; return this; }
        public Builder packagesCharged(BigDecimal packagesCharged) { this.packagesCharged = packagesCharged; return this; }
        public Builder tierAllocations(List<TierAllocationTrace> tierAllocations) { this.tierAllocations = tierAllocations; return this; }
        public Builder minimumCommitmentAmount(BigDecimal minimumCommitmentAmount) { this.minimumCommitmentAmount = minimumCommitmentAmount; return this; }
        public Builder commitmentTopUpAmount(BigDecimal commitmentTopUpAmount) { this.commitmentTopUpAmount = commitmentTopUpAmount; return this; }
        public Builder preRoundingAmount(BigDecimal preRoundingAmount) { this.preRoundingAmount = preRoundingAmount; return this; }
        public Builder finalAmount(Money finalAmount) { this.finalAmount = finalAmount; return this; }
        public Builder roundingMode(String roundingMode) { this.roundingMode = roundingMode; return this; }
        public Builder formulaSummary(String formulaSummary) { this.formulaSummary = formulaSummary; return this; }
        public Builder extraDetails(Map<String, Object> extraDetails) { this.extraDetails = extraDetails; return this; }

        public ChargeCalculationOutcome build() {
            return new ChargeCalculationOutcome(
                    componentId, componentName, chargeType, metricId, metricCode,
                    aggregationId, aggregationRevision, originalQuantity, freeAllowanceQuantity,
                    consumedAllowanceQuantity, billableQuantity, appliedUnitPrice, packageSize,
                    packageRoundingPolicy, packagesCharged, tierAllocations,
                    minimumCommitmentAmount, commitmentTopUpAmount, preRoundingAmount,
                    finalAmount, roundingMode, formulaSummary, extraDetails
            );
        }
    }
}
