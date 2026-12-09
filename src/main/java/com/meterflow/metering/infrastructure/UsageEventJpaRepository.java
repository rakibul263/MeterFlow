package com.meterflow.metering.infrastructure;

import com.meterflow.metering.domain.UsageEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UsageEventJpaRepository extends JpaRepository<UsageEvent, UUID> {

    boolean existsByMetricId(UUID metricId);

    Optional<UsageEvent> findByOrganizationIdAndIdempotencyKey(UUID organizationId, String idempotencyKey);

    Page<UsageEvent> findByOrganizationIdOrderByEventTimestampDesc(UUID organizationId, Pageable pageable);

    Page<UsageEvent> findByOrganizationIdAndCustomerIdOrderByEventTimestampDesc(
            UUID organizationId,
            UUID customerId,
            Pageable pageable
    );
}

