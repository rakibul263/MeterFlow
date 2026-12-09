package com.meterflow.catalogue.api;

import java.math.BigDecimal;

/**
 * Contiguous half-open tier interval [lowerBound, upperBound) for tier strategies.
 */
public record TierSpec(
        int tierIndex,
        BigDecimal lowerBound,
        BigDecimal upperBound,
        BigDecimal unitPrice,
        BigDecimal flatFee
) {
}
