package com.meterflow.catalogue.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PricingComponentJpaRepository extends JpaRepository<PricingComponentEntity, UUID> {

    List<PricingComponentEntity> findByPricingPlanVersionIdOrderBySortOrderAsc(UUID pricingPlanVersionId);

    void deleteByPricingPlanVersionId(UUID pricingPlanVersionId);
}
