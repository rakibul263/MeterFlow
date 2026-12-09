package com.meterflow.simulation.application;

import com.meterflow.simulation.api.PricingSimulationLineResponse;
import com.meterflow.simulation.api.PricingSimulationResponse;
import com.meterflow.simulation.infrastructure.persistence.PricingSimulationEntity;
import com.meterflow.simulation.infrastructure.persistence.PricingSimulationLineEntity;

import java.util.List;

public final class SimulationMapper {

    private SimulationMapper() {
    }

    public static PricingSimulationLineResponse toLineResponse(PricingSimulationLineEntity e) {
        return new PricingSimulationLineResponse(
                e.getId(),
                e.getLineNumber(),
                e.getBucketKey(),
                e.getMetricId(),
                e.getMetricCode(),
                e.getMetricName(),
                e.getUsageAggregationId(),
                e.getOriginalAggregationRevision(),
                e.getSimulatedAggregationRevision(),
                e.getAggregatedQuantity(),
                e.getOriginalComponentName(),
                e.getOriginalChargeType(),
                e.getOriginalRuleSummary(),
                e.getOriginalAmount(),
                e.getAlternativeComponentName(),
                e.getAlternativeChargeType(),
                e.getAlternativeRuleSummary(),
                e.getAlternativeAmount(),
                e.getDifferenceAmount(),
                e.getCurrency(),
                e.getExplanationReason(),
                e.getLineMetadata()
        );
    }

    public static PricingSimulationResponse toResponse(
            PricingSimulationEntity e,
            List<PricingSimulationLineEntity> lines
    ) {
        return new PricingSimulationResponse(
                e.getId(),
                e.getOrganizationId(),
                e.getCustomerId(),
                e.getSubscriptionId(),
                e.getSubscriptionPeriodId(),
                e.getOriginalInvoiceId(),
                e.getParentSimulationId(),
                e.getBillingPeriodStart(),
                e.getBillingPeriodEnd(),
                e.getGranularity(),
                e.getOriginalPlanId(),
                e.getOriginalPlanVersionId(),
                e.getAlternativePlanId(),
                e.getAlternativePlanVersionId(),
                e.getCurrency(),
                e.getComparisonBasis(),
                e.isTaxComparable(),
                e.isRevisionDriftDetected(),
                e.getSourceAggregationRevisions(),
                e.getOriginalUsageAmount(),
                e.getOriginalRecurringAmount(),
                e.getOriginalComparableSubtotal(),
                e.getOriginalTaxAmount(),
                e.getOriginalProrationExcluded(),
                e.getOriginalInvoiceGrandTotal(),
                e.getSimulatedUsageAmount(),
                e.getSimulatedRecurringAmount(),
                e.getSimulatedComparableSubtotal(),
                e.getSimulatedTaxAmount(),
                e.getSimulatedTotalComparable(),
                e.getDifferenceAmount(),
                e.getDifferencePercentage(),
                e.getCalculationEngineVersion(),
                e.getStatus(),
                e.getErrorSummary(),
                e.getExplanationSummary(),
                e.getNotes(),
                e.getCreatedByUserId(),
                e.getCreatedByIdentity(),
                e.getCreatedAt(),
                e.getCompletedAt(),
                lines.stream().map(SimulationMapper::toLineResponse).toList()
        );
    }
}
