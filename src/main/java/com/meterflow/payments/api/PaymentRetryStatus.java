package com.meterflow.payments.api;

public enum PaymentRetryStatus {
    SCHEDULED,
    CLAIMED,
    EXECUTED,
    CANCELLED,
    SKIPPED
}
