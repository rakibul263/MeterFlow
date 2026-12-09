package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CorrectionRequestStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CorrectionRequestJpaRepository extends JpaRepository<CorrectionRequestEntity, UUID> {

    Optional<CorrectionRequestEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CorrectionRequestEntity c where c.id = :id and c.organizationId = :orgId")
    Optional<CorrectionRequestEntity> findByIdAndOrganizationIdForUpdate(
            @Param("id") UUID id,
            @Param("orgId") UUID organizationId
    );

    @Query("""
            select count(c) > 0 from CorrectionRequestEntity c
            where c.invoiceId = :invoiceId
              and c.targetLineScope = :scope
              and c.status in (
                  com.meterflow.credits.api.CorrectionRequestStatus.PENDING_REVIEW,
                  com.meterflow.credits.api.CorrectionRequestStatus.APPROVED
              )
            """)
    boolean existsActiveForInvoiceScope(
            @Param("invoiceId") UUID invoiceId,
            @Param("scope") String targetLineScope
    );

    @Query("""
            select c from CorrectionRequestEntity c
            where c.organizationId = :orgId
              and (:customerId is null or c.customerId = :customerId)
              and (:invoiceId is null or c.invoiceId = :invoiceId)
              and (:status is null or c.status = :status)
            order by c.createdAt desc, c.id desc
            """)
    Page<CorrectionRequestEntity> searchCorrectionRequests(
            @Param("orgId") UUID organizationId,
            @Param("customerId") UUID customerId,
            @Param("invoiceId") UUID invoiceId,
            @Param("status") CorrectionRequestStatus status,
            Pageable pageable
    );
}
