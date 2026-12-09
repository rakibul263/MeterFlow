package com.meterflow.catalogue.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PricingCalculationTierAllocationJpaRepository
        extends JpaRepository<PricingCalculationTierAllocationEntity, UUID> {

    List<PricingCalculationTierAllocationEntity> findByPricingCalculationLineIdInOrderByTierIndexAsc(
            Collection<UUID> lineIds);
}
