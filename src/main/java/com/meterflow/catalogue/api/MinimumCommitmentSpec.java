package com.meterflow.catalogue.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;

/**
 * Minimum monetary commitment rule at either plan or component scope.
 */
public record MinimumCommitmentSpec(
        MinimumCommitmentScope scope,
        BigDecimal minimumAmount,
        CurrencyCode currency
) {
}
