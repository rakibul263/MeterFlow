package com.meterflow.webhook.infrastructure.persistence;

import com.meterflow.webhook.api.WebhookEventType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface WebhookEventJpaRepository extends JpaRepository<WebhookEventEntity, UUID> {

    Optional<WebhookEventEntity> findByOrganizationIdAndSourceEventIdAndEventType(
            UUID organizationId,
            UUID sourceEventId,
            WebhookEventType eventType
    );
}
