package com.meterflow.metering.infrastructure;

import com.meterflow.metering.domain.AggregationRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AggregationRunJpaRepository extends JpaRepository<AggregationRun, UUID> {

    Optional<AggregationRun> findByIdAndOrganizationId(UUID id, UUID organizationId);
}
