package com.meterflow.metering.infrastructure;

import com.meterflow.metering.domain.MetricFilter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface MetricFilterJpaRepository extends JpaRepository<MetricFilter, UUID> {

    List<MetricFilter> findByMetricDefinitionIdOrderByCreatedAtAsc(UUID metricDefinitionId);

    List<MetricFilter> findByMetricDefinitionIdIn(Collection<UUID> metricDefinitionIds);

    void deleteByMetricDefinitionId(UUID metricDefinitionId);
}

