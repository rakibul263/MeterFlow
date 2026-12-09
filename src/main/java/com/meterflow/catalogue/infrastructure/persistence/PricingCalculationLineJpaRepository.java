package com.meterflow.catalogue.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PricingCalculationLineJpaRepository extends JpaRepository<PricingCalculationLineEntity, UUID> {

    List<PricingCalculationLineEntity> findByPricingCalculationIdOrderBySortOrderAsc(UUID pricingCalculationId);
}
