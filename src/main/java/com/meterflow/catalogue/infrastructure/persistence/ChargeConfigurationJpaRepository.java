package com.meterflow.catalogue.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ChargeConfigurationJpaRepository extends JpaRepository<ChargeConfigurationEntity, UUID> {

    List<ChargeConfigurationEntity> findByPricingComponentIdIn(Collection<UUID> componentIds);
}
