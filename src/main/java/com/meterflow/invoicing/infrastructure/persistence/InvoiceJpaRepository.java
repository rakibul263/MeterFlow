package com.meterflow.invoicing.infrastructure.persistence;

import com.meterflow.invoicing.api.InvoiceStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InvoiceJpaRepository extends JpaRepository<InvoiceEntity, UUID>, JpaSpecificationExecutor<InvoiceEntity> {

    Optional<InvoiceEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from InvoiceEntity i where i.id = :id and i.organizationId = :orgId")
    Optional<InvoiceEntity> findByIdAndOrganizationIdForUpdate(
            @Param("id") UUID id,
            @Param("orgId") UUID orgId
    );

    @Query("""
            select i from InvoiceEntity i
            where i.subscriptionId = :subscriptionId
              and i.subscriptionPeriodId = :periodId
              and i.status in (com.meterflow.invoicing.api.InvoiceStatus.DRAFT, com.meterflow.invoicing.api.InvoiceStatus.FINALIZED)
            """)
    Optional<InvoiceEntity> findActiveForPeriod(
            @Param("subscriptionId") UUID subscriptionId,
            @Param("periodId") UUID periodId
    );

    Optional<InvoiceEntity> findFirstByOrganizationIdAndSubscriptionPeriodIdAndStatus(
            UUID organizationId,
            UUID subscriptionPeriodId,
            InvoiceStatus status
    );

    @Query("""
            select i from InvoiceEntity i
            where i.organizationId = :orgId
              and i.customerId = :customerId
              and i.status = com.meterflow.invoicing.api.InvoiceStatus.FINALIZED
              and i.billingPeriodStart < :windowEnd
              and i.billingPeriodEnd > :windowStart
            order by i.billingPeriodStart asc, i.createdAt asc
            """)
    List<InvoiceEntity> findFinalizedForCustomerOverlappingWindow(
            @Param("orgId") UUID orgId,
            @Param("customerId") UUID customerId,
            @Param("windowStart") Instant windowStart,
            @Param("windowEnd") Instant windowEnd
    );

    List<InvoiceEntity> findByOrganizationIdAndCustomerIdOrderByCreatedAtDescIdDesc(
            UUID organizationId,
            UUID customerId
    );

    int countByBillingRunIdAndStatus(UUID billingRunId, InvoiceStatus status);
}
