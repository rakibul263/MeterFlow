package com.meterflow.catalogue.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TierDefinitionJpaRepository extends JpaRepository<TierDefinitionEntity, UUID> {

    List<TierDefinitionEntity> findByPricingComponentIdInOrderByTierIndexAsc(Collection<UUID> componentIds);
}
