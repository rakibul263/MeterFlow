package com.meterflow.payments.api;

public enum PaymentProviderOutcome {
    SUCCEEDED,
    DECLINED,
    INSUFFICIENT_FUNDS,
    TEMPORARY_ERROR,
    TIMEOUT;

    public boolean isSucceeded() {
        return this == SUCCEEDED;
    }

    public boolean isUncertain() {
        return this == TIMEOUT;
    }

    public boolean isFailure() {
        return this == DECLINED || this == INSUFFICIENT_FUNDS || this == TEMPORARY_ERROR;
    }
}
