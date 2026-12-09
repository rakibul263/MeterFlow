package com.meterflow.webhook.api;

public enum WebhookDeliveryStatus {
    PENDING,
    PROCESSING,
    SUCCEEDED,
    RETRY_SCHEDULED,
    FAILED_PERMANENTLY,
    CANCELLED;

    public boolean isDispatchableAutomatically() {
        return this == PENDING || this == RETRY_SCHEDULED;
    }
}
