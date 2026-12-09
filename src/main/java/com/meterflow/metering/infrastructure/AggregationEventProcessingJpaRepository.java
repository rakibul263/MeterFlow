package com.meterflow.metering.infrastructure;

import com.meterflow.metering.domain.AggregationEventProcessingEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AggregationEventProcessingJpaRepository extends JpaRepository<AggregationEventProcessingEntity, UUID> {

    Page<AggregationEventProcessingEntity> findByAggregationIdOrderByEventTimestampDescUsageEventIdDesc(
            UUID aggregationId, Pageable pageable);
}
