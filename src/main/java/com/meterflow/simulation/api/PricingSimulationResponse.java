package com.meterflow.simulation.api;

import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record PricingSimulationResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID subscriptionId,
        UUID subscriptionPeriodId,
        UUID originalInvoiceId,
        UUID parentSimulationId,
        Instant billingPeriodStart,
        Instant billingPeriodEnd,
        WindowGranularity granularity,
        UUID originalPlanId,
        UUID originalPlanVersionId,
        UUID alternativePlanId,
        UUID alternativePlanVersionId,
        CurrencyCode currency,
        SimulationComparisonBasis comparisonBasis,
        boolean taxComparable,
        boolean revisionDriftDetected,
        Map<String, Object> sourceAggregationRevisions,
        BigDecimal originalUsageAmount,
        BigDecimal originalRecurringAmount,
        BigDecimal originalComparableSubtotal,
        BigDecimal originalTaxAmount,
        BigDecimal originalProrationExcluded,
        BigDecimal originalInvoiceGrandTotal,
        BigDecimal simulatedUsageAmount,
        BigDecimal simulatedRecurringAmount,
        BigDecimal simulatedComparableSubtotal,
        BigDecimal simulatedTaxAmount,
        BigDecimal simulatedTotalComparable,
        BigDecimal differenceAmount,
        BigDecimal differencePercentage,
        String calculationEngineVersion,
        SimulationStatus status,
        String errorSummary,
        Map<String, Object> explanationSummary,
        String notes,
        UUID createdByUserId,
        String createdByIdentity,
        Instant createdAt,
        Instant completedAt,
        List<PricingSimulationLineResponse> lines
) {
}
