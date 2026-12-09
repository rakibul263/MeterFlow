package com.meterflow.metering.infrastructure;

import com.meterflow.metering.domain.AggregationCheckpoint;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AggregationCheckpointJpaRepository extends JpaRepository<AggregationCheckpoint, String> {
}
