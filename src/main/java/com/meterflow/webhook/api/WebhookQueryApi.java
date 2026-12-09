package com.meterflow.webhook.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Public read boundary exported by {@code webhook::api} for reporting and operational inspection.
 */
public interface WebhookQueryApi {

    Optional<WebhookEndpointResponse> findEndpoint(UUID organizationId, UUID endpointId);

    Optional<WebhookDeliveryResponse> findDelivery(UUID organizationId, UUID deliveryId);

    long countDeliveriesByStatus(UUID organizationId, WebhookDeliveryStatus status);
}
