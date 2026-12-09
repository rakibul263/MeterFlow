package com.meterflow.catalogue.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface FreeAllowanceJpaRepository extends JpaRepository<FreeAllowanceEntity, UUID> {

    List<FreeAllowanceEntity> findByPricingComponentIdIn(Collection<UUID> componentIds);
}
