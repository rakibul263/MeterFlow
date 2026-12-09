package com.meterflow.webhook.api;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Arrays;

/**
 * Canonical webhook event types emitted by MeterFlow.
 */
public enum WebhookEventType {

    INVOICE_FINALISED("invoice.finalised"),
    PAYMENT_FAILED("payment.failed"),
    USAGE_THRESHOLD_REACHED("usage.threshold_reached");

    private final String wireName;

    WebhookEventType(String wireName) {
        this.wireName = wireName;
    }

    @JsonValue
    public String wireName() {
        return wireName;
    }

    @JsonCreator
    public static WebhookEventType fromWireName(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Webhook event type must not be blank.");
        }
        String normalized = value.trim();
        return Arrays.stream(values())
                .filter(e -> e.wireName.equalsIgnoreCase(normalized) || e.name().equalsIgnoreCase(normalized))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unsupported webhook event type: '" + value
                                + "'. Supported: invoice.finalised, payment.failed, usage.threshold_reached"
                ));
    }
}
