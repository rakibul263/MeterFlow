package com.meterflow.shared.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Immutable monetary value object enforcing explicit currency alignment and ADR-004
 * DECIMAL128 intermediate precision with single-point HALF_EVEN minor-unit rounding.
 */
public final class Money implements Comparable<Money> {

    public static final RoundingMode ROUNDING_MODE = RoundingMode.HALF_EVEN;
    public static final MathContext INTERMEDIATE_CONTEXT = MathContext.DECIMAL128;

    private final BigDecimal amount;
    private final CurrencyCode currency;

    private Money(BigDecimal amount, CurrencyCode currency) {
        this.amount = normalizeZero(amount, currency.minorUnitScale());
        this.currency = currency;
    }

    public static Money of(BigDecimal rawAmount, CurrencyCode currency) {
        Objects.requireNonNull(rawAmount, "amount must not be null");
        Objects.requireNonNull(currency, "currency must not be null");
        BigDecimal rounded = rawAmount.setScale(currency.minorUnitScale(), ROUNDING_MODE);
        return new Money(rounded, currency);
    }

    public static Money of(String rawAmount, CurrencyCode currency) {
        Objects.requireNonNull(rawAmount, "amount string must not be null");
        return of(new BigDecimal(rawAmount), currency);
    }

    public static Money ofNonNegative(BigDecimal rawAmount, CurrencyCode currency) {
        Objects.requireNonNull(rawAmount, "amount must not be null");
        if (rawAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Monetary amount must be non-negative: " + rawAmount);
        }
        return of(rawAmount, currency);
    }

    public static Money zero(CurrencyCode currency) {
        Objects.requireNonNull(currency, "currency must not be null");
        return new Money(BigDecimal.ZERO.setScale(currency.minorUnitScale(), ROUNDING_MODE), currency);
    }

    public BigDecimal amount() {
        return amount;
    }

    public CurrencyCode currency() {
        return currency;
    }

    public Money add(Money other) {
        validateCurrencyCompatibility(other);
        return of(this.amount.add(other.amount, INTERMEDIATE_CONTEXT), this.currency);
    }

    public Money subtract(Money other) {
        validateCurrencyCompatibility(other);
        return of(this.amount.subtract(other.amount, INTERMEDIATE_CONTEXT), this.currency);
    }

    public Money multiply(BigDecimal factor) {
        Objects.requireNonNull(factor, "factor must not be null");
        return of(this.amount.multiply(factor, INTERMEDIATE_CONTEXT), this.currency);
    }

    public Money max(Money other) {
        validateCurrencyCompatibility(other);
        return this.amount.compareTo(other.amount) >= 0 ? this : other;
    }

    public Money roundHalfEven() {
        return of(this.amount, this.currency);
    }

    public boolean isZero() {
        return amount.compareTo(BigDecimal.ZERO) == 0;
    }

    public boolean isNegative() {
        return amount.compareTo(BigDecimal.ZERO) < 0;
    }

    public void requireNonNegative() {
        if (isNegative()) {
            throw new IllegalArgumentException("Monetary amount must be non-negative: " + amount + " " + currency);
        }
    }

    public void validateCurrencyCompatibility(Money other) {
        Objects.requireNonNull(other, "other money must not be null");
        validateCurrencyCompatibility(other.currency);
    }

    public void validateCurrencyCompatibility(CurrencyCode otherCurrency) {
        Objects.requireNonNull(otherCurrency, "other currency must not be null");
        if (this.currency != otherCurrency) {
            throw new CurrencyMismatchException(this.currency, otherCurrency);
        }
    }

    @Override
    public int compareTo(Money other) {
        validateCurrencyCompatibility(other);
        return this.amount.compareTo(other.amount);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Money other)) {
            return false;
        }
        return currency == other.currency && amount.compareTo(other.amount) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(amount.stripTrailingZeros(), currency);
    }

    @Override
    public String toString() {
        return amount.toPlainString() + " " + currency.name();
    }

    private static BigDecimal normalizeZero(BigDecimal value, int scale) {
        if (value.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO.setScale(scale, ROUNDING_MODE);
        }
        return value.setScale(scale, ROUNDING_MODE);
    }
}
