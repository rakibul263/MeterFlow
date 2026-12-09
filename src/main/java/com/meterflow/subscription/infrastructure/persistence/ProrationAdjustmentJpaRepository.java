package com.meterflow.subscription.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProrationAdjustmentJpaRepository extends JpaRepository<ProrationAdjustmentEntity, UUID> {

    Optional<ProrationAdjustmentEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Optional<ProrationAdjustmentEntity> findBySubscriptionChangeIdAndOrganizationId(
            UUID subscriptionChangeId,
            UUID organizationId
    );

    Page<ProrationAdjustmentEntity> findBySubscriptionIdAndOrganizationIdOrderByCalculatedAtDesc(
            UUID subscriptionId,
            UUID organizationId,
            Pageable pageable
    );

    List<ProrationAdjustmentEntity> findBySubscriptionIdOrderByCalculatedAtDesc(UUID subscriptionId);
}
