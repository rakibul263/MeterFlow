package com.meterflow.livespend.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Metric-level usage quantity and estimated charge breakdown inside a billing period.
 */
public record MetricSpendBreakdownItem(
        UUID metricId,
        String metricCode,
        String metricName,
        String unit,
        String aggregationType,
        String chargeType,
        UUID pricingComponentId,
        String componentName,
        BigDecimal usageQuantity,
        BigDecimal freeAllowanceDeducted,
        BigDecimal billableQuantity,
        BigDecimal estimatedCharge,
        CurrencyCode currency
) {
}
