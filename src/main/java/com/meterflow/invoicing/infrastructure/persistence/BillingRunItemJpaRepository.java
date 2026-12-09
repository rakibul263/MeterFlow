package com.meterflow.invoicing.infrastructure.persistence;

import com.meterflow.invoicing.api.BillingRunItemStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BillingRunItemJpaRepository extends JpaRepository<BillingRunItemEntity, UUID> {

    Optional<BillingRunItemEntity> findByBillingRunIdAndSubscriptionIdAndSubscriptionPeriodId(
            UUID billingRunId,
            UUID subscriptionId,
            UUID subscriptionPeriodId
    );

    Page<BillingRunItemEntity> findByBillingRunIdAndOrganizationIdOrderByPartitionIdAscIdAsc(
            UUID billingRunId,
            UUID organizationId,
            Pageable pageable
    );

    Page<BillingRunItemEntity> findByBillingRunIdAndOrganizationIdAndStatusOrderByPartitionIdAscIdAsc(
            UUID billingRunId,
            UUID organizationId,
            BillingRunItemStatus status,
            Pageable pageable
    );

    List<BillingRunItemEntity> findByBillingRunIdAndStatusInOrderByIdAsc(
            UUID billingRunId,
            Collection<BillingRunItemStatus> statuses
    );

    @Query("""
            select i.id from BillingRunItemEntity i
            where i.billingRunId = :runId
              and i.partitionId = :partitionId
              and i.status in :statuses
              and i.id > :afterId
            order by i.id asc
            """)
    List<UUID> findNextPartitionItemIds(
            @Param("runId") UUID runId,
            @Param("partitionId") int partitionId,
            @Param("statuses") Collection<BillingRunItemStatus> statuses,
            @Param("afterId") UUID afterId,
            Pageable pageable
    );

    @Query("""
            select i.id from BillingRunItemEntity i
            where i.billingRunId = :runId
              and i.partitionId = :partitionId
              and i.status in :statuses
            order by i.id asc
            """)
    List<UUID> findFirstPartitionItemIds(
            @Param("runId") UUID runId,
            @Param("partitionId") int partitionId,
            @Param("statuses") Collection<BillingRunItemStatus> statuses,
            Pageable pageable
    );

    int countByBillingRunId(UUID billingRunId);

    int countByBillingRunIdAndStatus(UUID billingRunId, BillingRunItemStatus status);

    @Query("select distinct i.partitionId from BillingRunItemEntity i where i.billingRunId = :runId and i.status in :statuses order by i.partitionId asc")
    List<Integer> findActivePartitionIds(
            @Param("runId") UUID runId,
            @Param("statuses") Collection<BillingRunItemStatus> statuses
    );
}
