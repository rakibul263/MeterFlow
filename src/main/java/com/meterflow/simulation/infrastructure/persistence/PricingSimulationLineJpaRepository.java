package com.meterflow.simulation.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PricingSimulationLineJpaRepository extends JpaRepository<PricingSimulationLineEntity, UUID> {

    List<PricingSimulationLineEntity> findBySimulationIdOrderByLineNumberAsc(UUID simulationId);
}
