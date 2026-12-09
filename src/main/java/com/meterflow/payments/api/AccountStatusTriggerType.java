package com.meterflow.payments.api;

public enum AccountStatusTriggerType {
    PAYMENT_FAILED,
    PAYMENT_SUCCEEDED,
    CREDITS_SETTLED,
    DUNNING_EXHAUSTED,
    ADMIN_HOLD,
    ADMIN_RELEASE,
    RECONCILIATION
}
