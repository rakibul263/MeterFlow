package com.meterflow.webhook.infrastructure.persistence;

import com.meterflow.webhook.api.WebhookSecretStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookEndpointSecretJpaRepository extends JpaRepository<WebhookEndpointSecretEntity, UUID> {

    Optional<WebhookEndpointSecretEntity> findByWebhookEndpointIdAndStatus(
            UUID webhookEndpointId,
            WebhookSecretStatus status
    );

    @Query(value = """
            SELECT * FROM webhook_endpoint_secrets
            WHERE webhook_endpoint_id = :endpointId AND status = 'ACTIVE'
            FOR UPDATE
            """, nativeQuery = true)
    Optional<WebhookEndpointSecretEntity> findActiveForUpdate(@Param("endpointId") UUID endpointId);

    List<WebhookEndpointSecretEntity> findByWebhookEndpointIdOrderBySecretVersionDesc(UUID webhookEndpointId);

    Optional<WebhookEndpointSecretEntity> findFirstByWebhookEndpointIdOrderBySecretVersionDesc(UUID webhookEndpointId);
}
