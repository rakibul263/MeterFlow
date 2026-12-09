package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.ChargeCalculationOutcome;
import com.meterflow.catalogue.api.PricingPeriod;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Immutable evaluated result produced by {@link PricingCalculationEngine}.
 */
public record PricingPlanEvaluationResult(
        UUID organizationId,
        UUID customerId,
        UUID pricingPlanId,
        UUID pricingPlanVersionId,
        String planCode,
        String planName,
        int versionNumber,
        CurrencyCode currency,
        PricingPeriod pricingPeriod,
        Money subtotalBeforeCommitment,
        BigDecimal planMinimumCommitmentAmount,
        Money commitmentTopUpAmount,
        BigDecimal preRoundingTotal,
        Money finalTotalAmount,
        String roundingMode,
        List<LineWithOrder> lines,
        Map<String, Object> traceSummary
) {
    public record LineWithOrder(int sortOrder, ChargeCalculationOutcome outcome) {
    }
}
