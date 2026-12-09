package com.meterflow.webhook.api;

public enum WebhookAttemptTriggerType {
    AUTOMATIC,
    BACKOFF_RETRY,
    MANUAL_REPLAY
}
