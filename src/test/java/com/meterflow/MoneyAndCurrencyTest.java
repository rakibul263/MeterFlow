package com.meterflow;

import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.CurrencyMismatchException;
import com.meterflow.shared.domain.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests enforcing ADR-004 Money precision, HALF_EVEN rounding, BDT/USD currency separation,
 * and negative-amount safeguards.
 */
class MoneyAndCurrencyTest {

    @Test
    void enforcesHalfEvenRoundingAcrossBdtAndUsd() {
        assertThat(Money.of(new BigDecimal("10.005"), CurrencyCode.BDT).amount())
                .isEqualByComparingTo("10.00");
        assertThat(Money.of(new BigDecimal("10.015"), CurrencyCode.BDT).amount())
                .isEqualByComparingTo("10.02");
        assertThat(Money.of(new BigDecimal("10.025"), CurrencyCode.USD).amount())
                .isEqualByComparingTo("10.02");
        assertThat(Money.of(new BigDecimal("-0.001"), CurrencyCode.USD).amount())
                .isEqualByComparingTo("0.00");
        assertThat(Money.of(new BigDecimal("0.000250").multiply(new BigDecimal("1000"), Money.INTERMEDIATE_CONTEXT),
                CurrencyCode.USD).amount()).isEqualByComparingTo("0.25");
    }

    @Test
    void preservesDecimal128IntermediatePrecisionBeforeSingleRounding() {
        Money unitRate = Money.of("0.00", CurrencyCode.USD);
        BigDecimal rawHighPrecision = new BigDecimal("0.0001234567890123456789")
                .multiply(new BigDecimal("99999"), Money.INTERMEDIATE_CONTEXT);
        Money result = Money.of(rawHighPrecision, CurrencyCode.USD);

        assertThat(unitRate.isZero()).isTrue();
        assertThat(result.amount()).isEqualByComparingTo("12.35");
        assertThat(Money.of("100.00", CurrencyCode.USD).multiply(new BigDecimal("0.3333333333333333")).amount())
                .isEqualByComparingTo("33.33");
    }

    @Test
    void rejectsCrossCurrencyArithmeticAndUnsupportedCurrencies() {
        Money bdt = Money.of("500.00", CurrencyCode.BDT);
        Money usd = Money.of("500.00", CurrencyCode.USD);

        assertThatThrownBy(() -> bdt.add(usd)).isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> bdt.subtract(usd)).isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> bdt.max(usd)).isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> bdt.compareTo(usd)).isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> bdt.validateCurrencyCompatibility(CurrencyCode.USD))
                .isInstanceOf(CurrencyMismatchException.class);

        assertThatThrownBy(() -> CurrencyCode.fromCode("EUR"))
                .isInstanceOf(CurrencyCode.UnsupportedCurrencyException.class);
        assertThatThrownBy(() -> CurrencyCode.fromCode(" "))
                .isInstanceOf(CurrencyCode.UnsupportedCurrencyException.class);
    }

    @Test
    void enforcesNonNegativePolicyWhenRequested() {
        assertThatThrownBy(() -> Money.ofNonNegative(new BigDecimal("-0.01"), CurrencyCode.BDT))
                .isInstanceOf(IllegalArgumentException.class);

        Money negativeSigned = Money.of(new BigDecimal("-5.00"), CurrencyCode.BDT);
        assertThat(negativeSigned.isNegative()).isTrue();
        assertThatThrownBy(negativeSigned::requireNonNegative)
                .isInstanceOf(IllegalArgumentException.class);
    }
}
