package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.DisputeStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface DisputeJpaRepository extends JpaRepository<DisputeEntity, UUID> {

    Optional<DisputeEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from DisputeEntity d where d.id = :id and d.organizationId = :orgId")
    Optional<DisputeEntity> findByIdAndOrganizationIdForUpdate(
            @Param("id") UUID id,
            @Param("orgId") UUID organizationId
    );

    @Query("""
            select d from DisputeEntity d
            where d.organizationId = :orgId
              and (:customerId is null or d.customerId = :customerId)
              and (:invoiceId is null or d.invoiceId = :invoiceId)
              and (:status is null or d.status = :status)
            order by d.createdAt desc, d.id desc
            """)
    Page<DisputeEntity> searchDisputes(
            @Param("orgId") UUID organizationId,
            @Param("customerId") UUID customerId,
            @Param("invoiceId") UUID invoiceId,
            @Param("status") DisputeStatus status,
            Pageable pageable
    );
}
