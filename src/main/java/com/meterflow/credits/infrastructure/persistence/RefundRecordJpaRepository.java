package com.meterflow.credits.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface RefundRecordJpaRepository extends JpaRepository<RefundRecordEntity, UUID> {

    boolean existsByCreditNoteId(UUID creditNoteId);

    Optional<RefundRecordEntity> findByCreditNoteIdAndOrganizationId(UUID creditNoteId, UUID organizationId);
}
