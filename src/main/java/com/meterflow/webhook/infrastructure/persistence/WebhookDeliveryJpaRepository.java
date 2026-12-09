package com.meterflow.webhook.infrastructure.persistence;

import com.meterflow.webhook.api.WebhookDeliveryStatus;
import com.meterflow.webhook.api.WebhookEventType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookDeliveryJpaRepository extends JpaRepository<WebhookDeliveryEntity, UUID> {

    Optional<WebhookDeliveryEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Query(value = """
            SELECT * FROM webhook_deliveries
            WHERE id = :id AND organization_id = :orgId
            FOR UPDATE
            """, nativeQuery = true)
    Optional<WebhookDeliveryEntity> findForUpdateByIdAndOrganizationId(
            @Param("id") UUID id,
            @Param("orgId") UUID orgId
    );

    @Query(value = """
            SELECT * FROM webhook_deliveries
            WHERE id = :id
              AND status IN ('PENDING', 'RETRY_SCHEDULED')
              AND (next_retry_at IS NULL OR next_retry_at <= :now)
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<WebhookDeliveryEntity> claimDueById(
            @Param("id") UUID id,
            @Param("now") Instant now
    );

    @Query(value = """
            SELECT id FROM webhook_deliveries
            WHERE status IN ('PENDING', 'RETRY_SCHEDULED')
              AND (next_retry_at IS NULL OR next_retry_at <= :now)
            ORDER BY COALESCE(next_retry_at, created_at) ASC, id ASC
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findDueDeliveryIds(
            @Param("now") Instant now,
            @Param("batchSize") int batchSize
    );

    @Query(value = """
            SELECT id FROM webhook_deliveries
            WHERE organization_id = :orgId
              AND status IN ('PENDING', 'RETRY_SCHEDULED')
              AND (next_retry_at IS NULL OR next_retry_at <= :now)
            ORDER BY COALESCE(next_retry_at, created_at) ASC, id ASC
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findDueDeliveryIdsForOrganization(
            @Param("orgId") UUID organizationId,
            @Param("now") Instant now,
            @Param("batchSize") int batchSize
    );

    @Query(value = """
            SELECT id FROM webhook_deliveries
            WHERE status = 'PROCESSING'
              AND lease_expires_at IS NOT NULL
              AND lease_expires_at <= :now
            ORDER BY lease_expires_at ASC, id ASC
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findStaleProcessingIds(
            @Param("now") Instant now,
            @Param("batchSize") int batchSize
    );

    @Query(value = """
            SELECT * FROM webhook_deliveries
            WHERE id = :id
              AND status = 'PROCESSING'
              AND lease_expires_at IS NOT NULL
              AND lease_expires_at <= :now
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<WebhookDeliveryEntity> claimStaleProcessingById(
            @Param("id") UUID id,
            @Param("now") Instant now
    );

    @Query("""
            select d from WebhookDeliveryEntity d
            where d.organizationId = :orgId
              and (:endpointId is null or d.webhookEndpointId = :endpointId)
              and (:status is null or d.status = :status)
              and (:eventType is null or d.eventType = :eventType)
            order by d.createdAt desc, d.id desc
            """)
    Page<WebhookDeliveryEntity> searchDeliveries(
            @Param("orgId") UUID organizationId,
            @Param("endpointId") UUID endpointId,
            @Param("status") WebhookDeliveryStatus status,
            @Param("eventType") WebhookEventType eventType,
            Pageable pageable
    );

    long countByOrganizationIdAndStatus(UUID organizationId, WebhookDeliveryStatus status);

    @Query("""
            select count(d) from WebhookDeliveryEntity d
            where d.status in (
                com.meterflow.webhook.api.WebhookDeliveryStatus.PENDING,
                com.meterflow.webhook.api.WebhookDeliveryStatus.RETRY_SCHEDULED
            )
            """)
    long countPendingOrScheduledDeliveries();
}
