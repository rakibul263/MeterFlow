package com.meterflow.shared.domain;

import com.meterflow.shared.exception.InfrastructureErrorCode;
import com.meterflow.shared.exception.MeterFlowException;

/**
 * Thrown when arithmetic or configuration operations combine incompatible currencies (e.g., BDT and USD).
 */
public class CurrencyMismatchException extends MeterFlowException {

    private final CurrencyCode expectedCurrency;
    private final CurrencyCode actualCurrency;

    public CurrencyMismatchException(CurrencyCode expectedCurrency, CurrencyCode actualCurrency) {
        super(
                InfrastructureErrorCode.CURRENCY_MISMATCH,
                "Currency mismatch: expected " + expectedCurrency + " but got " + actualCurrency + "."
        );
        this.expectedCurrency = expectedCurrency;
        this.actualCurrency = actualCurrency;
    }

    public CurrencyMismatchException(String message, CurrencyCode expectedCurrency, CurrencyCode actualCurrency) {
        super(InfrastructureErrorCode.CURRENCY_MISMATCH, message);
        this.expectedCurrency = expectedCurrency;
        this.actualCurrency = actualCurrency;
    }

    public CurrencyCode getExpectedCurrency() {
        return expectedCurrency;
    }

    public CurrencyCode getActualCurrency() {
        return actualCurrency;
    }
}
