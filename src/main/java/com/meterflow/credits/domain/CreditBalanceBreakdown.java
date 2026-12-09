package com.meterflow.credits.domain;

import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;

import java.util.Objects;

/**
 * Immutable accounting breakdown derived from append-only credit ledger entries.
 * Formula: available = granted + purchased + netAdjusted + reversedApplications - applied - expired - reversedGrants.
 */
public record CreditBalanceBreakdown(
        CurrencyCode currency,
        Money grantedTotal,
        Money purchasedTotal,
        Money appliedTotal,
        Money reversedTotal,
        Money expiredTotal,
        Money adjustedTotal,
        Money availableBalance
) {
    public CreditBalanceBreakdown {
        Objects.requireNonNull(currency, "currency is required");
        grantedTotal.validateCurrencyCompatibility(currency);
        purchasedTotal.validateCurrencyCompatibility(currency);
        appliedTotal.validateCurrencyCompatibility(currency);
        reversedTotal.validateCurrencyCompatibility(currency);
        expiredTotal.validateCurrencyCompatibility(currency);
        adjustedTotal.validateCurrencyCompatibility(currency);
        availableBalance.validateCurrencyCompatibility(currency);
        grantedTotal.requireNonNegative();
        purchasedTotal.requireNonNegative();
        appliedTotal.requireNonNegative();
        expiredTotal.requireNonNegative();
        if (availableBalance.isNegative()) {
            throw new CreditsException(
                    CreditsErrorCode.LEDGER_INVARIANT_VIOLATION,
                    "Available credit balance cannot be negative: " + availableBalance
            );
        }
        Money expected = grantedTotal
                .add(purchasedTotal)
                .add(adjustedTotal)
                .add(reversedTotal)
                .subtract(appliedTotal)
                .subtract(expiredTotal);
        if (expected.compareTo(availableBalance) != 0) {
            throw new CreditsException(
                    CreditsErrorCode.LEDGER_INVARIANT_VIOLATION,
                    "Balance projection " + availableBalance + " does not reconcile with ledger formula sum " + expected
            );
        }
    }
}
