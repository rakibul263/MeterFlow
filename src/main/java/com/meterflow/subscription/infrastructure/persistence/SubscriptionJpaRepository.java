package com.meterflow.subscription.infrastructure.persistence;

import com.meterflow.subscription.api.SubscriptionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionJpaRepository extends JpaRepository<SubscriptionEntity, UUID> {

    Optional<SubscriptionEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    boolean existsByOrganizationIdAndCustomerIdAndPricingPlanIdAndStatusIn(
            UUID organizationId,
            UUID customerId,
            UUID pricingPlanId,
            Collection<SubscriptionStatus> statuses
    );

    @Query("""
            select s from SubscriptionEntity s
            where s.organizationId = :orgId
              and (:customerId is null or s.customerId = :customerId)
              and (:status is null or s.status = :status)
            order by s.createdAt desc, s.id desc
            """)
    Page<SubscriptionEntity> searchSubscriptions(
            @Param("orgId") UUID orgId,
            @Param("customerId") UUID customerId,
            @Param("status") SubscriptionStatus status,
            Pageable pageable
    );

    List<SubscriptionEntity> findByOrganizationIdOrderByCreatedAtDescIdDesc(UUID organizationId);

    List<SubscriptionEntity> findByOrganizationIdAndCustomerIdOrderByCreatedAtDescIdDesc(
            UUID organizationId,
            UUID customerId
    );

    Page<SubscriptionEntity> findByStatusInOrderByUpdatedAtAscIdAsc(
            Collection<SubscriptionStatus> statuses,
            Pageable pageable
    );

    long countByStatus(SubscriptionStatus status);

    @Query(value = """
            SELECT id FROM subscriptions
            WHERE status = 'TRIALING'
              AND trial_end IS NOT NULL
              AND trial_end <= :now
            ORDER BY trial_end ASC, id ASC
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findDueTrialIds(
            @Param("now") Instant now,
            @Param("batchSize") int batchSize
    );

    @Query(value = """
            SELECT * FROM subscriptions
            WHERE id = :id
              AND status = 'TRIALING'
              AND trial_end IS NOT NULL
              AND trial_end <= :now
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<SubscriptionEntity> claimDueTrialById(
            @Param("id") UUID id,
            @Param("now") Instant now
    );

    @Query(value = """
            SELECT id FROM subscriptions
            WHERE status = 'ACTIVE'
              AND current_period_end IS NOT NULL
              AND current_period_end <= :now
            ORDER BY current_period_end ASC, id ASC
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findDueActivePeriodIds(
            @Param("now") Instant now,
            @Param("batchSize") int batchSize
    );

    @Query(value = """
            SELECT * FROM subscriptions
            WHERE id = :id
              AND status = 'ACTIVE'
              AND current_period_end IS NOT NULL
              AND current_period_end <= :now
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<SubscriptionEntity> claimDueActiveById(
            @Param("id") UUID id,
            @Param("now") Instant now
    );

    @Query(value = """
            SELECT * FROM subscriptions
            WHERE id = :id AND organization_id = :orgId
            FOR UPDATE
            """, nativeQuery = true)
    Optional<SubscriptionEntity> findForUpdateByIdAndOrganizationId(
            @Param("id") UUID id,
            @Param("orgId") UUID orgId
    );

    @Query(value = """
            SELECT * FROM subscriptions
            WHERE organization_id = :orgId
              AND customer_id = :customerId
              AND status IN ('ACTIVE', 'PAST_DUE', 'SUSPENDED')
            ORDER BY created_at ASC, id ASC
            FOR UPDATE
            """, nativeQuery = true)
    List<SubscriptionEntity> findForUpdateCustomerBillableSubscriptions(
            @Param("orgId") UUID orgId,
            @Param("customerId") UUID customerId
    );
}
