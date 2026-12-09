package com.meterflow.webhook.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WebhookEndpointEventSubscriptionJpaRepository
        extends JpaRepository<WebhookEndpointEventSubscriptionEntity, UUID> {

    List<WebhookEndpointEventSubscriptionEntity> findByWebhookEndpointIdOrderByEventTypeAsc(UUID endpointId);

    void deleteByWebhookEndpointId(UUID endpointId);
}
