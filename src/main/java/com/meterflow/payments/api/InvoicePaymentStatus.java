package com.meterflow.payments.api;

public enum InvoicePaymentStatus {
    NOT_REQUIRED,
    UNPAID,
    PARTIALLY_PAID,
    PAID,
    PAST_DUE,
    SUSPENDED,
    SETTLED_BY_CREDITS
}
