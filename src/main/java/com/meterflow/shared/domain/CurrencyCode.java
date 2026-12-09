package com.meterflow.shared.domain;

import com.meterflow.shared.exception.InfrastructureErrorCode;
import com.meterflow.shared.exception.MeterFlowException;

import java.util.Currency;
import java.util.Locale;

/**
 * Supported billing currencies per ADR-004 (no implicit FX conversion permitted).
 */
public enum CurrencyCode {

    BDT("Bangladeshi Taka", 2),
    USD("US Dollar", 2);

    private final String displayName;
    private final int minorUnitScale;

    CurrencyCode(String displayName, int minorUnitScale) {
        this.displayName = displayName;
        this.minorUnitScale = minorUnitScale;
    }

    public String displayName() {
        return displayName;
    }

    public int minorUnitScale() {
        return minorUnitScale;
    }

    public Currency toJavaCurrency() {
        return Currency.getInstance(name());
    }

    public static CurrencyCode fromCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            throw new UnsupportedCurrencyException("Currency code is required. Supported currencies: BDT, USD.");
        }
        String normalized = rawCode.trim().toUpperCase(Locale.ROOT);
        for (CurrencyCode value : values()) {
            if (value.name().equals(normalized)) {
                return value;
            }
        }
        throw new UnsupportedCurrencyException(
                "Unsupported currency '" + rawCode + "'. Supported currencies: BDT, USD.");
    }

    public static final class UnsupportedCurrencyException extends MeterFlowException {
        public UnsupportedCurrencyException(String message) {
            super(InfrastructureErrorCode.UNSUPPORTED_CURRENCY, message);
        }
    }
}
