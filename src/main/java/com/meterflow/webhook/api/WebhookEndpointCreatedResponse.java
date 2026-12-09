package com.meterflow.webhook.api;

/**
 * One-time response emitted ONLY upon initial creation or secret rotation.
 */
public record WebhookEndpointCreatedResponse(
        WebhookEndpointResponse endpoint,
        String signingSecret,
        int secretVersion,
        String secretNotice
) {
}
