package com.meterflow.invoicing.infrastructure.persistence;

import com.meterflow.invoicing.api.BillingRunStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface BillingRunJpaRepository extends JpaRepository<BillingRunEntity, UUID> {

    Optional<BillingRunEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Page<BillingRunEntity> findByOrganizationIdOrderByCreatedAtDescIdDesc(UUID organizationId, Pageable pageable);

    Page<BillingRunEntity> findByOrganizationIdAndStatusOrderByCreatedAtDescIdDesc(
            UUID organizationId,
            BillingRunStatus status,
            Pageable pageable
    );
}
