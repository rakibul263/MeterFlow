package com.meterflow.webhook.api;

public enum WebhookRetryDecision {
    NONE,
    SUCCEEDED,
    RETRY_SCHEDULED,
    FAILED_PERMANENTLY
}
