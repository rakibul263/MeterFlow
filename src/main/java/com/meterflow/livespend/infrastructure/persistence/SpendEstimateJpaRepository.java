package com.meterflow.livespend.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpendEstimateJpaRepository extends JpaRepository<SpendEstimateEntity, UUID> {

    Optional<SpendEstimateEntity> findByOrganizationIdAndSubscriptionIdAndSubscriptionPeriodId(
            UUID organizationId,
            UUID subscriptionId,
            UUID subscriptionPeriodId
    );

    List<SpendEstimateEntity> findByOrganizationIdAndCustomerIdOrderByBillingPeriodStartDescLastCalculatedAtDesc(
            UUID organizationId,
            UUID customerId
    );

    @Query("""
            select s from SpendEstimateEntity s
            where s.organizationId = :orgId
              and (:customerId is null or s.customerId = :customerId)
              and (:subscriptionId is null or s.subscriptionId = :subscriptionId)
            order by s.billingPeriodStart desc, s.lastCalculatedAt desc
            """)
    Page<SpendEstimateEntity> searchHistory(
            @Param("orgId") UUID orgId,
            @Param("customerId") UUID customerId,
            @Param("subscriptionId") UUID subscriptionId,
            Pageable pageable
    );

    @Modifying
    @Query(value = """
            UPDATE spend_estimates
            SET needs_refresh = TRUE,
                dirty_since = COALESCE(dirty_since, :now),
                updated_at = :now
            WHERE organization_id = :orgId
              AND (:customerId IS NULL OR customer_id = :customerId)
              AND (:subscriptionId IS NULL OR subscription_id = :subscriptionId)
            """, nativeQuery = true)
    int markDirtyForScope(
            @Param("orgId") UUID orgId,
            @Param("customerId") UUID customerId,
            @Param("subscriptionId") UUID subscriptionId,
            @Param("now") Instant now
    );

    @Query(value = """
            SELECT id FROM spend_estimates
            WHERE needs_refresh = TRUE OR last_calculated_at <= :staleCutoff
            ORDER BY needs_refresh DESC, dirty_since ASC NULLS LAST, last_calculated_at ASC, id ASC
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findDueEstimateIds(
            @Param("staleCutoff") Instant staleCutoff,
            @Param("batchSize") int batchSize
    );

    @Query(value = """
            SELECT * FROM spend_estimates
            WHERE id = :id
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<SpendEstimateEntity> claimByIdForUpdate(@Param("id") UUID id);
}
