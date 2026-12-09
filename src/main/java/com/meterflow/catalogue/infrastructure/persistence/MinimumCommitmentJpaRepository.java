package com.meterflow.catalogue.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface MinimumCommitmentJpaRepository extends JpaRepository<MinimumCommitmentEntity, UUID> {

    List<MinimumCommitmentEntity> findByPricingPlanVersionId(UUID pricingPlanVersionId);

    void deleteByPricingPlanVersionId(UUID pricingPlanVersionId);
}
