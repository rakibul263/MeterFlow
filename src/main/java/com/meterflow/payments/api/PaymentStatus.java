package com.meterflow.payments.api;

public enum PaymentStatus {
    PENDING,
    PROCESSING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
    REQUIRES_REVIEW;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }

    public boolean isInFlight() {
        return this == PENDING || this == PROCESSING || this == REQUIRES_REVIEW;
    }
}
