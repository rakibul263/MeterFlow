package com.meterflow.metering.application;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.metering.api.AggregationRevisionDto;
import com.meterflow.metering.api.AggregationRunResponse;
import com.meterflow.metering.api.AggregationRunType;
import com.meterflow.metering.api.AggregationWindow;
import com.meterflow.metering.api.RecomputeAggregationRequest;
import com.meterflow.metering.api.TracedSourceEventResponse;
import com.meterflow.metering.api.UsageAggregationQueryApi;
import com.meterflow.metering.api.UsageAggregationResponse;
import com.meterflow.metering.api.UsageAggregationTraceResponse;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.metering.domain.AggregationEventProcessingEntity;
import com.meterflow.metering.domain.AggregationRevision;
import com.meterflow.metering.domain.AggregationRun;
import com.meterflow.metering.domain.MeteringErrorCode;
import com.meterflow.metering.domain.MeteringException;
import com.meterflow.metering.domain.MetricDefinition;
import com.meterflow.metering.domain.UsageAggregation;
import com.meterflow.metering.domain.UsageEvent;
import com.meterflow.metering.infrastructure.AggregationEventProcessingJpaRepository;
import com.meterflow.metering.infrastructure.AggregationRevisionJpaRepository;
import com.meterflow.metering.infrastructure.AggregationRunJpaRepository;
import com.meterflow.metering.infrastructure.MetricDefinitionJpaRepository;
import com.meterflow.metering.infrastructure.UsageAggregationJpaRepository;
import com.meterflow.metering.infrastructure.UsageEventJpaRepository;
import com.meterflow.shared.api.PagedResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Facade service implementing {@link UsageAggregationQueryApi}, tenant-scoped traceability queries,
 * controlled recomputation, and independent reconciliation runs.
 */
@Service
public class AggregationQueryAndRecomputationService implements UsageAggregationQueryApi {

    private final OrganizationContextResolver organizationContextResolver;
    private final MetricDefinitionJpaRepository metricRepository;
    private final UsageAggregationJpaRepository aggregationRepository;
    private final AggregationRevisionJpaRepository revisionRepository;
    private final AggregationEventProcessingJpaRepository processingRepository;
    private final UsageEventJpaRepository usageEventRepository;
    private final AggregationRunJpaRepository runRepository;
    private final AggregationTransactionalExecutor transactionalExecutor;
    private final RunAuditService runAuditService;
    private final AggregationCacheService cacheService;
    private final AggregationMetrics metrics;

    public AggregationQueryAndRecomputationService(
            OrganizationContextResolver organizationContextResolver,
            MetricDefinitionJpaRepository metricRepository,
            UsageAggregationJpaRepository aggregationRepository,
            AggregationRevisionJpaRepository revisionRepository,
            AggregationEventProcessingJpaRepository processingRepository,
            UsageEventJpaRepository usageEventRepository,
            AggregationRunJpaRepository runRepository,
            AggregationTransactionalExecutor transactionalExecutor,
            RunAuditService runAuditService,
            AggregationCacheService cacheService,
            AggregationMetrics metrics
    ) {
        this.organizationContextResolver = organizationContextResolver;
        this.metricRepository = metricRepository;
        this.aggregationRepository = aggregationRepository;
        this.revisionRepository = revisionRepository;
        this.processingRepository = processingRepository;
        this.usageEventRepository = usageEventRepository;
        this.runRepository = runRepository;
        this.transactionalExecutor = transactionalExecutor;
        this.runAuditService = runAuditService;
        this.cacheService = cacheService;
        this.metrics = metrics;
    }

    @Transactional(readOnly = true)
    public PagedResponse<UsageAggregationResponse> listAggregations(
            String organizationHeader,
            UUID customerId,
            UUID metricId,
            WindowGranularity granularity,
            Instant windowStartFrom,
            Instant windowEndTo,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<UsageAggregation> rows = aggregationRepository.searchTenantAggregations(
                tenant.organizationId(), customerId, metricId, granularity, windowStartFrom, windowEndTo, pageable);

        Map<UUID, String> metricCodes = resolveMetricCodes(rows.getContent());
        return PagedResponse.from(rows.map(row -> AggregationTransactionalExecutor.toResponse(
                row, metricCodes.getOrDefault(row.getMetricDefinitionId(), "UNKNOWN"))));
    }

    @Transactional(readOnly = true)
    public UsageAggregationResponse getAggregation(String organizationHeader, UUID aggregationId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);

        Optional<UsageAggregationResponse> cached = cacheService.get(tenant.organizationId(), aggregationId);
        if (cached.isPresent()) {
            return cached.get();
        }

        UsageAggregation entity = aggregationRepository.findByIdAndOrganizationId(aggregationId, tenant.organizationId())
                .orElseThrow(() -> new MeteringException(
                        MeteringErrorCode.AGGREGATION_NOT_FOUND,
                        "Usage aggregation result not found."
                ));
        String metricCode = metricRepository.findById(entity.getMetricDefinitionId())
                .map(MetricDefinition::getCode)
                .orElse("UNKNOWN");
        UsageAggregationResponse response = AggregationTransactionalExecutor.toResponse(entity, metricCode);
        cacheService.put(response);
        return response;
    }

    @Transactional(readOnly = true)
    public UsageAggregationTraceResponse getAggregationTrace(
            String organizationHeader,
            UUID aggregationId,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);

        UsageAggregation entity = aggregationRepository.findByIdAndOrganizationId(aggregationId, tenant.organizationId())
                .orElseThrow(() -> new MeteringException(
                        MeteringErrorCode.AGGREGATION_NOT_FOUND,
                        "Usage aggregation result not found."
                ));

        MetricDefinition metric = metricRepository.findById(entity.getMetricDefinitionId())
                .orElseThrow(() -> new MeteringException(
                        MeteringErrorCode.METRIC_NOT_FOUND,
                        "Metric definition for aggregation not found."
                ));

        List<AggregationRevisionDto> revisionDtos = revisionRepository
                .findTop20ByAggregationIdOrderByRevisionNumberDesc(entity.getId()).stream()
                .map(this::toRevisionDto)
                .toList();

        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<AggregationEventProcessingEntity> procPage = processingRepository
                .findByAggregationIdOrderByEventTimestampDescUsageEventIdDesc(entity.getId(), pageable);

        List<UUID> eventIds = procPage.getContent().stream()
                .map(AggregationEventProcessingEntity::getUsageEventId)
                .toList();
        Map<UUID, UsageEvent> eventsById = eventIds.isEmpty()
                ? Map.of()
                : usageEventRepository.findAllById(eventIds).stream()
                        .collect(Collectors.toMap(UsageEvent::getId, e -> e));

        PagedResponse<TracedSourceEventResponse> sourceEvents = PagedResponse.from(procPage.map(proc -> {
            UsageEvent ev = eventsById.get(proc.getUsageEventId());
            return new TracedSourceEventResponse(
                    proc.getUsageEventId(),
                    ev != null ? ev.getCustomerId() : entity.getCustomerId(),
                    ev != null ? ev.getMetricCodeSnapshot() : metric.getCode(),
                    ev != null ? ev.getQuantity() : null,
                    proc.getEventTimestamp(),
                    ev != null ? ev.getIngestedAt() : proc.getProcessedAt(),
                    proc.getContributionStatus(),
                    proc.getContributedValue(),
                    ev != null ? ev.getLateArrivalStatus() : null,
                    proc.getAppliedAtRevision()
            );
        }));

        return new UsageAggregationTraceResponse(
                entity.getId(),
                entity.getOrganizationId(),
                entity.getCustomerId(),
                metric.getId(),
                metric.getCode(),
                metric.getName(),
                metric.getUnit(),
                entity.getAggregationType(),
                metric.getEventProperty(),
                entity.getGranularity(),
                entity.getWindowStart(),
                entity.getWindowEnd(),
                entity.getAppliedFiltersSnapshot(),
                entity.getAggregatedValue(),
                entity.getLatestValueText(),
                entity.getLatestValueType(),
                entity.getEventCount(),
                entity.getResultRevision(),
                entity.getSourceVersion(),
                entity.getCalculatedAt(),
                revisionDtos,
                sourceEvents
        );
    }

    public AggregationRunResponse triggerRecompute(String organizationHeader, RecomputeAggregationRequest request) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        AggregationWindow window = parseWindow(request.granularity(), request.windowStart(), request.windowEnd());
        return executeRunForOrganization(
                tenant.organizationId(),
                request.customerId(),
                request.metricId(),
                window,
                request.isReconcileOnly(),
                request.isApplyCorrectionsOnMismatch()
        );
    }

    @Transactional(readOnly = true)
    public AggregationRunResponse getRun(String organizationHeader, UUID runId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        AggregationRun run = runRepository.findByIdAndOrganizationId(runId, tenant.organizationId())
                .orElseThrow(() -> new MeteringException(
                        MeteringErrorCode.AGGREGATION_RUN_NOT_FOUND,
                        "Aggregation run not found."
                ));
        return toRunResponse(run, null);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UsageAggregationResponse> findAggregation(
            UUID organizationId,
            UUID customerId,
            UUID metricId,
            WindowGranularity granularity,
            Instant windowStart,
            Instant windowEnd
    ) {
        MetricDefinition metric = metricRepository.findByIdAndOrganizationId(metricId, organizationId)
                .orElseThrow(() -> new MeteringException(
                        MeteringErrorCode.METRIC_NOT_FOUND,
                        "Billable metric not found in organization."
                ));
        return aggregationRepository
                .findByOrganizationIdAndCustomerIdAndMetricDefinitionIdAndGranularityAndWindowStartAndWindowEndAndAggregationType(
                        organizationId, customerId, metric.getId(), granularity, windowStart, windowEnd,
                        metric.getAggregationType())
                .map(row -> AggregationTransactionalExecutor.toResponse(row, metric.getCode()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UsageAggregationResponse> findAggregationById(
            UUID organizationId,
            UUID aggregationId
    ) {
        return aggregationRepository.findByIdAndOrganizationId(aggregationId, organizationId)
                .map(row -> {
                    String metricCode = metricRepository.findById(row.getMetricDefinitionId())
                            .map(MetricDefinition::getCode)
                            .orElse("UNKNOWN");
                    return AggregationTransactionalExecutor.toResponse(row, metricCode);
                });
    }

    @Override
    public UsageAggregationResponse recomputeWindow(
            UUID organizationId,
            UUID customerId,
            UUID metricId,
            AggregationWindow window
    ) {
        AggregationRunResponse run = executeRunForOrganization(
                organizationId, customerId, metricId, window, false, true);
        return run.result();
    }

    public AggregationRunResponse executeRunForOrganization(
            UUID organizationId,
            UUID customerId,
            UUID metricId,
            AggregationWindow window,
            boolean reconcileOnly,
            boolean applyCorrectionsOnMismatch
    ) {
        MetricDefinition metric = metricRepository.findByIdAndOrganizationId(metricId, organizationId)
                .orElseThrow(() -> new MeteringException(
                        MeteringErrorCode.METRIC_NOT_FOUND,
                        "Billable metric not found in organization."
                ));

        AggregationRunType runType = reconcileOnly
                ? AggregationRunType.RECONCILIATION
                : AggregationRunType.RECOMPUTATION;

        var sample = metrics.startSample();
        AggregationRun run = runAuditService.startRun(
                organizationId, runType, customerId, metric.getId(),
                window.granularity(), window.windowStart(), window.windowEnd());

        try {
            var outcome = transactionalExecutor.execute(
                    run.getId(),
                    organizationId,
                    customerId,
                    metric,
                    window,
                    reconcileOnly,
                    applyCorrectionsOnMismatch
            );
            AggregationRun completed = runAuditService.completeRun(
                    run.getId(),
                    outcome.eventsProcessed(),
                    outcome.eventsSkipped(),
                    outcome.eventsCorrected(),
                    outcome.mismatches()
            );
            metrics.stopProcessingTimer(sample);
            metrics.recordRun(runType, completed.getStatus());
            return toRunResponse(completed, outcome.aggregationResult());
        } catch (Exception ex) {
            metrics.stopProcessingTimer(sample);
            runAuditService.failRun(run.getId(), ex.getMessage());
            metrics.recordRun(runType, com.meterflow.metering.api.AggregationRunStatus.FAILED);
            throw ex;
        }
    }

    private AggregationWindow parseWindow(WindowGranularity granularity, Instant start, Instant end) {
        try {
            return new AggregationWindow(granularity, start, end);
        } catch (IllegalArgumentException ex) {
            throw new MeteringException(MeteringErrorCode.INVALID_AGGREGATION_WINDOW, ex.getMessage());
        }
    }

    private Map<UUID, String> resolveMetricCodes(List<UsageAggregation> rows) {
        List<UUID> metricIds = rows.stream().map(UsageAggregation::getMetricDefinitionId).distinct().toList();
        if (metricIds.isEmpty()) {
            return Map.of();
        }
        return metricRepository.findAllById(metricIds).stream()
                .collect(Collectors.toMap(MetricDefinition::getId, MetricDefinition::getCode));
    }

    private AggregationRevisionDto toRevisionDto(AggregationRevision r) {
        return new AggregationRevisionDto(
                r.getId(),
                r.getRevisionNumber(),
                r.getReason(),
                r.getPreviousValue(),
                r.getNewValue(),
                r.getPreviousEventCount(),
                r.getNewEventCount(),
                r.getTriggerEventId(),
                r.getRunId(),
                r.getCreatedAt()
        );
    }

    private AggregationRunResponse toRunResponse(AggregationRun run, UsageAggregationResponse result) {
        return new AggregationRunResponse(
                run.getId(),
                run.getOrganizationId(),
                run.getRunType(),
                run.getStatus(),
                run.getTargetCustomerId(),
                run.getTargetMetricId(),
                run.getGranularity(),
                run.getWindowStart(),
                run.getWindowEnd(),
                run.getEventsProcessed(),
                run.getEventsSkipped(),
                run.getEventsCorrected(),
                run.getMismatchCount(),
                run.getMismatchDetails(),
                run.getFailureReason(),
                run.getStartedAt(),
                run.getCompletedAt(),
                result
        );
    }
}
