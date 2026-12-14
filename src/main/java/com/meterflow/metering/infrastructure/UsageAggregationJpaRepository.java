package com.meterflow.metering.infrastructure;

import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.metering.domain.UsageAggregation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface UsageAggregationJpaRepository extends JpaRepository<UsageAggregation, UUID> {

    Optional<UsageAggregation> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Optional<UsageAggregation> findByOrganizationIdAndCustomerIdAndMetricDefinitionIdAndGranularityAndWindowStartAndWindowEndAndAggregationType(
            UUID organizationId,
            UUID customerId,
            UUID metricDefinitionId,
            WindowGranularity granularity,
            Instant windowStart,
            Instant windowEnd,
            AggregationType aggregationType
    );

    @Query("""
            select a from UsageAggregation a
            where a.organizationId = :orgId
              and (:customerId is null or a.customerId = :customerId)
              and (:metricId is null or a.metricDefinitionId = :metricId)
              and (:granularity is null or a.granularity = :granularity)
              and (cast(:windowStartFrom as timestamp) is null or a.windowStart >= :windowStartFrom)
              and (cast(:windowEndTo as timestamp) is null or a.windowEnd <= :windowEndTo)
            order by a.windowStart desc, a.calculatedAt desc
            """)
    Page<UsageAggregation> searchTenantAggregations(
            @Param("orgId") UUID orgId,
            @Param("customerId") UUID customerId,
            @Param("metricId") UUID metricId,
            @Param("granularity") WindowGranularity granularity,
            @Param("windowStartFrom") Instant windowStartFrom,
            @Param("windowEndTo") Instant windowEndTo,
            Pageable pageable
    );
}
