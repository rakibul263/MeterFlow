package com.meterflow.metering.application;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.CreateMetricRequest;
import com.meterflow.metering.api.MetricCatalogueApi;
import com.meterflow.metering.api.MetricFilterDto;
import com.meterflow.metering.api.MetricResponse;
import com.meterflow.metering.api.MetricStatus;
import com.meterflow.metering.api.PropertyDataType;
import com.meterflow.metering.api.UpdateMetricRequest;
import com.meterflow.metering.domain.MetricCodeNormalizer;
import com.meterflow.metering.domain.MetricConfigurationValidator;
import com.meterflow.metering.domain.MetricDefinition;
import com.meterflow.metering.domain.MetricFilter;
import com.meterflow.metering.domain.MeteringErrorCode;
import com.meterflow.metering.domain.MeteringException;
import com.meterflow.metering.domain.PropertyValidator;
import com.meterflow.metering.infrastructure.MetricDefinitionJpaRepository;
import com.meterflow.metering.infrastructure.MetricFilterJpaRepository;
import com.meterflow.metering.infrastructure.UsageEventJpaRepository;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Application service governing creation, retrieval, updates, filtering, and archival of billable metrics.
 */
@Service
public class MetricCatalogueService implements MetricCatalogueApi {

    private final MetricDefinitionJpaRepository metricRepository;
    private final MetricFilterJpaRepository filterRepository;
    private final UsageEventJpaRepository usageEventRepository;
    private final OrganizationContextResolver organizationContextResolver;
    private final AuditRecorder auditRecorder;
    private final ClockProvider clockProvider;

    public MetricCatalogueService(
            MetricDefinitionJpaRepository metricRepository,
            MetricFilterJpaRepository filterRepository,
            UsageEventJpaRepository usageEventRepository,
            OrganizationContextResolver organizationContextResolver,
            AuditRecorder auditRecorder,
            ClockProvider clockProvider
    ) {
        this.metricRepository = metricRepository;
        this.filterRepository = filterRepository;
        this.usageEventRepository = usageEventRepository;
        this.organizationContextResolver = organizationContextResolver;
        this.auditRecorder = auditRecorder;
        this.clockProvider = clockProvider;
    }

    @Transactional
    public MetricResponse createMetric(String organizationHeader, CreateMetricRequest request, String clientIp) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        String code = MetricCodeNormalizer.normalize(request.code());
        String sourceCode = request.sourceMetricCode() != null && !request.sourceMetricCode().isBlank()
                ? MetricCodeNormalizer.normalize(request.sourceMetricCode())
                : code;

        String eventProperty = normalizeOptionalProperty(request.eventProperty());
        PropertyDataType propertyType = resolvePropertyType(request.aggregationType(), eventProperty, request.eventPropertyType());
        MetricConfigurationValidator.validateMetricConfiguration(
                request.aggregationType(), eventProperty, propertyType, request.filters());

        if (metricRepository.existsByOrganizationIdAndCode(tenant.organizationId(), code)) {
            throw new MeteringException(
                    MeteringErrorCode.METRIC_ALREADY_EXISTS,
                    "A metric with code '" + code + "' already exists in this organization."
            );
        }

        Map<String, Object> metadata = PropertyValidator.validateAndCanonicalizeProperties(
                request.metadata(), 20, 64, 512);
        Instant now = clockProvider.now();

        MetricDefinition metric = new MetricDefinition(
                UuidV7Generator.next(),
                tenant.organizationId(),
                code,
                sourceCode,
                request.name().trim(),
                request.description() != null && !request.description().isBlank() ? request.description().trim() : null,
                request.unit().trim(),
                request.aggregationType(),
                eventProperty,
                propertyType,
                metadata,
                now
        );

        try {
            metricRepository.saveAndFlush(metric);
        } catch (DataIntegrityViolationException ex) {
            throw new MeteringException(
                    MeteringErrorCode.METRIC_ALREADY_EXISTS,
                    "A metric with code '" + code + "' already exists in this organization."
            );
        }

        List<MetricFilter> savedFilters = persistFilters(metric.getId(), request.filters(), now);

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "METRIC_CREATED",
                "MetricDefinition",
                metric.getId(),
                Map.of("code", metric.getCode(), "aggregationType", metric.getAggregationType().name()),
                clientIp
        ));

        return toResponse(metric, savedFilters);
    }

    @Transactional(readOnly = true)
    public PagedResponse<MetricResponse> listMetrics(
            String organizationHeader,
            MetricStatus status,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(
                Math.max(0, page),
                Math.min(Math.max(1, size), 100),
                Sort.by(Sort.Direction.DESC, "createdAt")
        );

        Page<MetricDefinition> metrics = status != null
                ? metricRepository.findByOrganizationIdAndStatus(tenant.organizationId(), status, pageable)
                : metricRepository.findByOrganizationId(tenant.organizationId(), pageable);

        List<UUID> metricIds = metrics.getContent().stream().map(MetricDefinition::getId).toList();
        Map<UUID, List<MetricFilter>> filtersByMetricId = metricIds.isEmpty()
                ? Map.of()
                : filterRepository.findByMetricDefinitionIdIn(metricIds).stream()
                        .collect(Collectors.groupingBy(MetricFilter::getMetricDefinitionId));

        return PagedResponse.from(metrics.map(m -> toResponse(m, filtersByMetricId.getOrDefault(m.getId(), List.of()))));
    }

    @Transactional(readOnly = true)
    public MetricResponse getMetric(String organizationHeader, UUID metricId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        MetricDefinition metric = loadTenantMetric(tenant.organizationId(), metricId);
        List<MetricFilter> filters = filterRepository.findByMetricDefinitionIdOrderByCreatedAtAsc(metric.getId());
        return toResponse(metric, filters);
    }

    @Transactional
    public MetricResponse updateMetric(
            String organizationHeader,
            UUID metricId,
            UpdateMetricRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);
        MetricDefinition metric = loadTenantMetric(tenant.organizationId(), metricId);

        if (!metric.isActive()) {
            throw new MeteringException(
                    MeteringErrorCode.METRIC_ARCHIVED,
                    "Archived metrics are immutable and cannot be modified."
            );
        }

        AggregationType nextAgg = request.aggregationType() != null ? request.aggregationType() : metric.getAggregationType();
        String nextEventProperty = request.eventProperty() != null
                ? normalizeOptionalProperty(request.eventProperty())
                : metric.getEventProperty();
        PropertyDataType nextPropType = request.eventPropertyType() != null
                ? resolvePropertyType(nextAgg, nextEventProperty, request.eventPropertyType())
                : resolvePropertyType(nextAgg, nextEventProperty, metric.getEventPropertyType());

        boolean structuralChange = nextAgg != metric.getAggregationType()
                || !java.util.Objects.equals(nextEventProperty, metric.getEventProperty());
        if (structuralChange && usageEventRepository.existsByMetricId(metric.getId())) {
            throw new MeteringException(
                    MeteringErrorCode.METRIC_IN_USE,
                    "Cannot change aggregationType or eventProperty after usage events have been recorded."
            );
        }

        MetricConfigurationValidator.validateMetricConfiguration(nextAgg, nextEventProperty, nextPropType, request.filters());
        Map<String, Object> nextMetadata = request.metadata() != null
                ? PropertyValidator.validateAndCanonicalizeProperties(request.metadata(), 20, 64, 512)
                : metric.getMetadata();

        Instant now = clockProvider.now();
        metric.update(
                request.name(),
                request.description(),
                request.unit(),
                nextAgg,
                nextEventProperty,
                nextPropType,
                nextMetadata,
                now
        );

        List<MetricFilter> currentFilters;
        if (request.filters() != null) {
            filterRepository.deleteByMetricDefinitionId(metric.getId());
            filterRepository.flush();
            currentFilters = persistFilters(metric.getId(), request.filters(), now);
        } else {
            currentFilters = filterRepository.findByMetricDefinitionIdOrderByCreatedAtAsc(metric.getId());
        }

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "METRIC_UPDATED",
                "MetricDefinition",
                metric.getId(),
                Map.of("code", metric.getCode(), "aggregationType", metric.getAggregationType().name()),
                clientIp
        ));

        return toResponse(metric, currentFilters);
    }

    @Transactional
    public MetricResponse archiveMetric(String organizationHeader, UUID metricId, String clientIp) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);
        MetricDefinition metric = loadTenantMetric(tenant.organizationId(), metricId);

        if (metric.isActive()) {
            metric.archive(clockProvider.now());
            auditRecorder.record(new AuditEventCommand(
                    tenant.actorUserId(),
                    tenant.actorRole(),
                    tenant.organizationId(),
                    "METRIC_ARCHIVED",
                    "MetricDefinition",
                    metric.getId(),
                    Map.of("code", metric.getCode()),
                    clientIp
            ));
        }
        List<MetricFilter> filters = filterRepository.findByMetricDefinitionIdOrderByCreatedAtAsc(metric.getId());
        return toResponse(metric, filters);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MetricResponse> findActiveByOrganizationAndCode(UUID organizationId, String code) {
        String normalized = MetricCodeNormalizer.normalize(code);
        return metricRepository.findByOrganizationIdAndCode(organizationId, normalized)
                .filter(MetricDefinition::isActive)
                .map(m -> toResponse(m, filterRepository.findByMetricDefinitionIdOrderByCreatedAtAsc(m.getId())));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MetricResponse> findByOrganizationAndId(UUID organizationId, UUID metricId) {
        return metricRepository.findByIdAndOrganizationId(metricId, organizationId)
                .map(m -> toResponse(m, filterRepository.findByMetricDefinitionIdOrderByCreatedAtAsc(m.getId())));
    }

    private MetricDefinition loadTenantMetric(UUID organizationId, UUID metricId) {
        return metricRepository.findByIdAndOrganizationId(metricId, organizationId)
                .orElseThrow(() -> new MeteringException(
                        MeteringErrorCode.METRIC_NOT_FOUND,
                        "Billable metric not found."
                ));
    }

    private List<MetricFilter> persistFilters(UUID metricId, List<MetricFilterDto> filterDtos, Instant now) {
        if (filterDtos == null || filterDtos.isEmpty()) {
            return List.of();
        }
        List<MetricFilter> entities = new ArrayList<>(filterDtos.size());
        for (MetricFilterDto dto : filterDtos) {
            Object normalizedValue = MetricConfigurationValidator.validateAndNormalizeFilterValue(dto);
            entities.add(new MetricFilter(
                    UuidV7Generator.next(),
                    metricId,
                    dto.propertyName().trim(),
                    dto.propertyType(),
                    dto.operator(),
                    normalizedValue,
                    now
            ));
        }
        return filterRepository.saveAll(entities);
    }

    private String normalizeOptionalProperty(String rawProperty) {
        if (rawProperty == null || rawProperty.isBlank()) {
            return null;
        }
        return PropertyValidator.validatePropertyName(rawProperty, 64);
    }

    private PropertyDataType resolvePropertyType(
            AggregationType aggregationType,
            String eventProperty,
            PropertyDataType requestedType
    ) {
        if (eventProperty == null) {
            return requestedType;
        }
        if (requestedType != null) {
            return requestedType;
        }
        return switch (aggregationType) {
            case SUM, MAXIMUM, LATEST_VALUE -> PropertyDataType.NUMBER;
            case UNIQUE_COUNT, COUNT -> null;
        };
    }

    private MetricResponse toResponse(MetricDefinition metric, List<MetricFilter> filters) {
        List<MetricFilterDto> filterDtos = filters.stream()
                .map(f -> new MetricFilterDto(f.getPropertyName(), f.getPropertyType(), f.getOperator(), f.unwrappedValue()))
                .toList();
        return new MetricResponse(
                metric.getId(),
                metric.getOrganizationId(),
                metric.getCode(),
                metric.getSourceMetricCode(),
                metric.getName(),
                metric.getDescription(),
                metric.getUnit(),
                metric.getAggregationType(),
                metric.getEventProperty(),
                metric.getEventPropertyType(),
                metric.getStatus(),
                metric.isActive(),
                filterDtos,
                metric.getMetadata(),
                metric.getVersion(),
                metric.getCreatedAt(),
                metric.getUpdatedAt()
        );
    }
}
