package com.meterflow.webhook.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WebhookDeliveryAttemptJpaRepository extends JpaRepository<WebhookDeliveryAttemptEntity, UUID> {

    List<WebhookDeliveryAttemptEntity> findByWebhookDeliveryIdOrderByAttemptNumberAsc(UUID webhookDeliveryId);

    Page<WebhookDeliveryAttemptEntity> findByWebhookDeliveryIdAndOrganizationIdOrderByAttemptNumberDesc(
            UUID webhookDeliveryId,
            UUID organizationId,
            Pageable pageable
    );
}
