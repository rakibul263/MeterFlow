package com.meterflow.simulation.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

public record PricingSimulationLineResponse(
        UUID id,
        int lineNumber,
        String bucketKey,
        UUID metricId,
        String metricCode,
        String metricName,
        UUID usageAggregationId,
        Long originalAggregationRevision,
        Long simulatedAggregationRevision,
        BigDecimal aggregatedQuantity,
        String originalComponentName,
        String originalChargeType,
        String originalRuleSummary,
        BigDecimal originalAmount,
        String alternativeComponentName,
        String alternativeChargeType,
        String alternativeRuleSummary,
        BigDecimal alternativeAmount,
        BigDecimal differenceAmount,
        CurrencyCode currency,
        String explanationReason,
        Map<String, Object> lineMetadata
) {
}
