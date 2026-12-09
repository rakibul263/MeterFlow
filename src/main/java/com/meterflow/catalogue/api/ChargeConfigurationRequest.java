package com.meterflow.catalogue.api;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Strategy-specific configuration payload attached to a pricing component.
 */
public record ChargeConfigurationRequest(
        BigDecimal flatAmount,
        BigDecimal unitPrice,
        BigDecimal packageSize,
        BigDecimal packagePrice,
        PackageRoundingPolicy packageRoundingPolicy,
        BigDecimal seatPrice,
        Boolean integerSeatsOnly,
        Map<String, Object> customConfig
) {
    public boolean isIntegerSeatsOnly() {
        return integerSeatsOnly == null || Boolean.TRUE.equals(integerSeatsOnly);
    }
}
