package com.meterflow.metering.application;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.metering.api.UsageEventSummaryResponse;
import com.meterflow.metering.domain.UsageEvent;
import com.meterflow.metering.infrastructure.UsageEventJpaRepository;
import com.meterflow.shared.api.PagedResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Tenant-scoped read query service allowing organizations to audit ingested raw usage events.
 */
@Service
public class UsageQueryService {

    private final OrganizationContextResolver organizationContextResolver;
    private final UsageEventJpaRepository usageEventRepository;

    public UsageQueryService(
            OrganizationContextResolver organizationContextResolver,
            UsageEventJpaRepository usageEventRepository
    ) {
        this.organizationContextResolver = organizationContextResolver;
        this.usageEventRepository = usageEventRepository;
    }

    @Transactional(readOnly = true)
    public PagedResponse<UsageEventSummaryResponse> listEvents(
            String organizationHeader,
            UUID customerId,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(
                Math.max(0, page),
                Math.min(Math.max(1, size), 100)
        );
        Page<UsageEvent> events = customerId != null
                ? usageEventRepository.findByOrganizationIdAndCustomerIdOrderByEventTimestampDesc(
                        tenant.organizationId(), customerId, pageable)
                : usageEventRepository.findByOrganizationIdOrderByEventTimestampDesc(
                        tenant.organizationId(), pageable);

        return PagedResponse.from(events.map(this::toSummary));
    }

    private UsageEventSummaryResponse toSummary(UsageEvent e) {
        return new UsageEventSummaryResponse(
                e.getId(),
                e.getOrganizationId(),
                e.getCustomerId(),
                e.getMetricId(),
                e.getMetricCodeSnapshot(),
                e.getBatchId(),
                e.getQuantity(),
                e.getEventTimestamp(),
                e.getIngestedAt(),
                e.getIdempotencyKey(),
                e.getLateArrivalStatus(),
                e.getProcessingStatus(),
                e.getProperties(),
                e.getSchemaVersion()
        );
    }
}

