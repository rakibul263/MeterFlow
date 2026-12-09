package com.meterflow.catalogue.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable value specification holding parameters for a charge component strategy.
 */
public record ChargeConfigurationSpec(
        CurrencyCode currency,
        BigDecimal flatAmount,
        BigDecimal unitPrice,
        BigDecimal packageSize,
        BigDecimal packagePrice,
        PackageRoundingPolicy packageRoundingPolicy,
        BigDecimal seatPrice,
        boolean integerSeatsOnly,
        Map<String, Object> customConfig
) {
    public ChargeConfigurationSpec {
        customConfig = customConfig == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(customConfig));
    }
}
