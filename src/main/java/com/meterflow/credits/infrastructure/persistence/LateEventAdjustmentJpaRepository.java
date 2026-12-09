package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.LateEventAdjustmentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface LateEventAdjustmentJpaRepository extends JpaRepository<LateEventAdjustmentEntity, UUID> {

    Optional<LateEventAdjustmentEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from LateEventAdjustmentEntity l where l.id = :id and l.organizationId = :orgId")
    Optional<LateEventAdjustmentEntity> findByIdAndOrganizationIdForUpdate(
            @Param("id") UUID id,
            @Param("orgId") UUID organizationId
    );

    Optional<LateEventAdjustmentEntity> findByOriginalInvoiceIdAndAggregationRevisionSignature(
            UUID originalInvoiceId,
            String aggregationRevisionSignature
    );

    @Query("""
            select l from LateEventAdjustmentEntity l
            where l.organizationId = :orgId
              and (:customerId is null or l.customerId = :customerId)
              and (:invoiceId is null or l.originalInvoiceId = :invoiceId)
              and (:status is null or l.status = :status)
            order by l.detectedAt desc, l.id desc
            """)
    Page<LateEventAdjustmentEntity> searchLateAdjustments(
            @Param("orgId") UUID organizationId,
            @Param("customerId") UUID customerId,
            @Param("invoiceId") UUID invoiceId,
            @Param("status") LateEventAdjustmentStatus status,
            Pageable pageable
    );
}
