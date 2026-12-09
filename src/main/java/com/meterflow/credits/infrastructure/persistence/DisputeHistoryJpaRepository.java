package com.meterflow.credits.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DisputeHistoryJpaRepository extends JpaRepository<DisputeHistoryEntity, UUID> {

    Page<DisputeHistoryEntity> findByDisputeIdAndOrganizationIdOrderByCreatedAtDescIdDesc(
            UUID disputeId,
            UUID organizationId,
            Pageable pageable
    );
}
