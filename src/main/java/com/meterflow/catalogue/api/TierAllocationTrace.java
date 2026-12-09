package com.meterflow.catalogue.api;

import java.math.BigDecimal;

/**
 * Immutable trace entry explaining how usage matched a single tier band.
 */
public record TierAllocationTrace(
        int tierIndex,
        BigDecimal lowerBound,
        BigDecimal upperBound,
        BigDecimal unitPrice,
        BigDecimal flatFee,
        BigDecimal allocatedQuantity,
        BigDecimal tierAmount,
        boolean selected
) {
}
