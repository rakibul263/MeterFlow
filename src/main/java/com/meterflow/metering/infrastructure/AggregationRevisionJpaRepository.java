package com.meterflow.metering.infrastructure;

import com.meterflow.metering.domain.AggregationRevision;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AggregationRevisionJpaRepository extends JpaRepository<AggregationRevision, UUID> {

    List<AggregationRevision> findTop20ByAggregationIdOrderByRevisionNumberDesc(UUID aggregationId);
}
