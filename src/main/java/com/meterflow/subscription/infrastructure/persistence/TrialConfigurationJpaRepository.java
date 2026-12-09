package com.meterflow.subscription.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface TrialConfigurationJpaRepository extends JpaRepository<TrialConfigurationEntity, UUID> {

    Optional<TrialConfigurationEntity> findByOrganizationIdAndPricingPlanVersionId(
            UUID organizationId,
            UUID pricingPlanVersionId
    );
}
