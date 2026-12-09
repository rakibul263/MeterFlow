package com.meterflow.webhook.api;

public enum WebhookFailureCategory {
    NONE,
    CONNECTION_ERROR,
    TIMEOUT,
    HTTP_4XX,
    HTTP_429,
    HTTP_5XX,
    SSRF_BLOCKED,
    REDIRECT_BLOCKED
}
