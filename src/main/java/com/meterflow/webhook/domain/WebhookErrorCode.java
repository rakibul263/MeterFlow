package com.meterflow.webhook.domain;

import com.meterflow.shared.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum WebhookErrorCode implements ErrorCode {

    ORGANIZATION_CONTEXT_REQUIRED(HttpStatus.BAD_REQUEST, "organization-context-required", "Organization context required"),
    ENDPOINT_NOT_FOUND(HttpStatus.NOT_FOUND, "webhook-endpoint-not-found", "Webhook endpoint not found"),
    DELIVERY_NOT_FOUND(HttpStatus.NOT_FOUND, "webhook-delivery-not-found", "Webhook delivery not found"),
    INVALID_WEBHOOK_URL(HttpStatus.valueOf(422), "invalid-webhook-url", "Webhook URL failed format, HTTPS, or SSRF validation"),
    SSRF_TARGET_REJECTED(HttpStatus.valueOf(422), "ssrf-target-rejected", "Destination host or resolved IP address is blocked by SSRF policy"),
    INVALID_EVENT_SUBSCRIPTION(HttpStatus.valueOf(422), "invalid-event-subscription", "At least one supported webhook event type is required"),
    INVALID_STATE_TRANSITION(HttpStatus.CONFLICT, "invalid-state-transition", "Invalid webhook delivery state transition"),
    ENDPOINT_INACTIVE(HttpStatus.CONFLICT, "webhook-endpoint-inactive", "Webhook endpoint is inactive and cannot receive manual replay"),
    REPLAY_IN_PROGRESS(HttpStatus.CONFLICT, "webhook-replay-in-progress", "Webhook delivery is already actively processing"),
    IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "idempotency-conflict", "Idempotency-Key reused with different request payload");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    WebhookErrorCode(HttpStatus status, String typeSlug, String title) {
        this.status = status;
        this.typeSlug = typeSlug;
        this.title = title;
    }

    @Override
    public String code() {
        return name();
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String typeSlug() {
        return typeSlug;
    }

    @Override
    public String title() {
        return title;
    }
}
