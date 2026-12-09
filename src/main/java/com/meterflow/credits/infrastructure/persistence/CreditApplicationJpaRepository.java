package com.meterflow.credits.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreditApplicationJpaRepository extends JpaRepository<CreditApplicationEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select ca from CreditApplicationEntity ca where ca.id = :id and ca.organizationId = :orgId")
    Optional<CreditApplicationEntity> findByIdAndOrganizationIdForUpdate(
            @Param("id") UUID id,
            @Param("orgId") UUID organizationId
    );

    List<CreditApplicationEntity> findByOrganizationIdAndInvoiceIdOrderByCreatedAtDescIdDesc(
            UUID organizationId,
            UUID invoiceId
    );
}
