package com.meterflow.credits.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CorrectionApprovalJpaRepository extends JpaRepository<CorrectionApprovalEntity, UUID> {

    List<CorrectionApprovalEntity> findByCorrectionRequestIdOrderByDecidedAtAscIdAsc(UUID correctionRequestId);
}
