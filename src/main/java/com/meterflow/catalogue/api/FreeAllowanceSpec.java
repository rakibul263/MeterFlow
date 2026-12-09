package com.meterflow.catalogue.api;

import com.meterflow.metering.api.WindowGranularity;

import java.math.BigDecimal;

/**
 * Included free usage units explicitly bound to a reset/calculation window granularity.
 */
public record FreeAllowanceSpec(
        BigDecimal allowanceQuantity,
        WindowGranularity windowGranularity,
        boolean rolloverAllowed
) {
}
