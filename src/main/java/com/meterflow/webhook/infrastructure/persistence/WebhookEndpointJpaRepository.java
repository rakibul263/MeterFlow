package com.meterflow.webhook.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookEndpointJpaRepository extends JpaRepository<WebhookEndpointEntity, UUID> {

    Optional<WebhookEndpointEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Query(value = """
            SELECT * FROM webhook_endpoints
            WHERE id = :id AND organization_id = :orgId
            FOR UPDATE
            """, nativeQuery = true)
    Optional<WebhookEndpointEntity> findForUpdateByIdAndOrganizationId(
            @Param("id") UUID id,
            @Param("orgId") UUID orgId
    );

    @Query("""
            select e from WebhookEndpointEntity e
            where e.organizationId = :orgId
              and (:active is null or e.active = :active)
              and (:customerId is null or e.customerId = :customerId)
            order by e.createdAt desc, e.id desc
            """)
    Page<WebhookEndpointEntity> searchEndpoints(
            @Param("orgId") UUID organizationId,
            @Param("customerId") UUID customerId,
            @Param("active") Boolean active,
            Pageable pageable
    );

    @Query(value = """
            SELECT e.* FROM webhook_endpoints e
            INNER JOIN webhook_endpoint_event_subscriptions s
                ON s.webhook_endpoint_id = e.id
            WHERE e.organization_id = :orgId
              AND e.active = TRUE
              AND s.event_type = :eventTypeWire
              AND (e.customer_id IS NULL OR e.customer_id = :customerId)
            ORDER BY e.created_at ASC, e.id ASC
            """, nativeQuery = true)
    List<WebhookEndpointEntity> findMatchingActiveEndpoints(
            @Param("orgId") UUID organizationId,
            @Param("customerId") UUID customerId,
            @Param("eventTypeWire") String eventTypeWire
    );
}
