package com.meterflow.subscription.infrastructure.persistence;

import com.meterflow.subscription.api.BillableSubscriptionPeriod;
import com.meterflow.subscription.api.SubscriptionPeriodStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionPeriodJpaRepository extends JpaRepository<SubscriptionPeriodEntity, UUID> {

    Optional<SubscriptionPeriodEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Optional<SubscriptionPeriodEntity> findFirstBySubscriptionIdAndStatusOrderByPeriodIndexDesc(
            UUID subscriptionId,
            SubscriptionPeriodStatus status
    );

    List<SubscriptionPeriodEntity> findBySubscriptionIdOrderByPeriodIndexDesc(UUID subscriptionId);

    @Query("select coalesce(max(p.periodIndex), -1) from SubscriptionPeriodEntity p where p.subscriptionId = :subscriptionId")
    int findMaxPeriodIndex(@Param("subscriptionId") UUID subscriptionId);

    @Query("""
            select new com.meterflow.subscription.api.BillableSubscriptionPeriod(
                p.id,
                s.organizationId,
                s.customerId,
                s.id,
                s.pricingPlanId,
                p.pricingPlanVersionId,
                s.currency,
                s.billingCycle,
                s.status,
                p.status,
                s.seatCount,
                s.usageEligible,
                p.periodIndex,
                p.periodStart,
                p.periodEnd,
                p.graceEndsAt,
                s.cancelledAt,
                s.pausedAt,
                p.closedAt
            )
            from SubscriptionPeriodEntity p
            join SubscriptionEntity s on s.id = p.subscriptionId
            where s.organizationId = :orgId
              and p.trial = false
              and (p.periodEnd <= :cutoff or (p.closedAt is not null and p.closedAt <= :cutoff))
            order by p.periodEnd asc, p.id asc
            """)
    List<BillableSubscriptionPeriod> findCandidateBillablePeriods(
            @Param("orgId") UUID orgId,
            @Param("cutoff") Instant cutoff
    );

    @Query("""
            select case
                     when p.closedAt is not null and p.closedAt < p.periodEnd then p.closedAt
                     else p.periodEnd
                   end
            from SubscriptionPeriodEntity p
            join SubscriptionEntity s on s.id = p.subscriptionId
            where s.organizationId = :orgId
              and s.customerId = :customerId
              and p.status <> com.meterflow.subscription.api.SubscriptionPeriodStatus.OPEN
              and p.periodStart <= :eventTs
              and p.periodEnd > :eventTs
            order by p.periodEnd desc
            """)
    List<Instant> findClosedBoundariesForTimestamp(
            @Param("orgId") UUID orgId,
            @Param("customerId") UUID customerId,
            @Param("eventTs") Instant eventTs
    );
}
