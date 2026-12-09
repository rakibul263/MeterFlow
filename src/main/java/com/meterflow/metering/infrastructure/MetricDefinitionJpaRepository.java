package com.meterflow.metering.infrastructure;

import com.meterflow.metering.api.MetricStatus;
import com.meterflow.metering.domain.MetricDefinition;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MetricDefinitionJpaRepository extends JpaRepository<MetricDefinition, UUID> {

    boolean existsByOrganizationIdAndCode(UUID organizationId, String code);

    Optional<MetricDefinition> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Optional<MetricDefinition> findByOrganizationIdAndCode(UUID organizationId, String code);

    List<MetricDefinition> findByOrganizationIdAndCodeIn(UUID organizationId, Collection<String> codes);

    List<MetricDefinition> findByOrganizationIdAndSourceMetricCodeAndActiveTrue(
            UUID organizationId, String sourceMetricCode);

    Page<MetricDefinition> findByOrganizationId(UUID organizationId, Pageable pageable);

    Page<MetricDefinition> findByOrganizationIdAndStatus(UUID organizationId, MetricStatus status, Pageable pageable);
}

