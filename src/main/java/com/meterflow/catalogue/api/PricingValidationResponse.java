package com.meterflow.catalogue.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.util.List;
import java.util.UUID;

/**
 * Result returned by the explicit plan-version validation endpoint.
 */
public record PricingValidationResponse(
        boolean valid,
        UUID pricingPlanVersionId,
        CurrencyCode currency,
        int componentCount,
        List<String> chargeTypesValidated,
        String message
) {
}
