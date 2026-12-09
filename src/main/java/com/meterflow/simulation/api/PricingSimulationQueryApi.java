package com.meterflow.simulation.api;

import java.util.Optional;
import java.util.UUID;

public interface PricingSimulationQueryApi {

    Optional<PricingSimulationResponse> findSimulation(UUID organizationId, UUID simulationId);
}
