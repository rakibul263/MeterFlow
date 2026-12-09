package com.meterflow.invoicing.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Public API snapshot of an effective-dated organization tax rule.
 */
public record TaxRuleResponse(
        UUID id,
        UUID organizationId,
        String code,
        String name,
        String description,
        TaxType taxType,
        BigDecimal ratePercent,
        TaxCalculationMode calculationMode,
        TaxCategoryScope appliesToCategory,
        int priorityOrder,
        Instant effectiveFrom,
        Instant effectiveTo,
        boolean active,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}
