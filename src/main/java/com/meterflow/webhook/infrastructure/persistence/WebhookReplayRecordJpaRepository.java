package com.meterflow.webhook.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookReplayRecordJpaRepository extends JpaRepository<WebhookReplayRecordEntity, UUID> {

    Optional<WebhookReplayRecordEntity> findByOrganizationIdAndIdempotencyKey(
            UUID organizationId,
            String idempotencyKey
    );

    List<WebhookReplayRecordEntity> findByWebhookDeliveryIdOrderByRequestedAtDesc(UUID webhookDeliveryId);
}
