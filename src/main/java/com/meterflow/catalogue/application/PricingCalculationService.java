package com.meterflow.catalogue.application;

import com.meterflow.catalogue.api.CalculatePricingRequest;
import com.meterflow.catalogue.api.ChargeCalculationOutcome;
import com.meterflow.catalogue.api.PricingCalculationLineResponse;
import com.meterflow.catalogue.api.PricingCalculationSummaryResponse;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingEngineApi;
import com.meterflow.catalogue.api.PricingPeriod;
import com.meterflow.catalogue.api.ResolvedUsageInput;
import com.meterflow.catalogue.api.TierAllocationTrace;
import com.meterflow.catalogue.domain.CatalogueErrorCode;
import com.meterflow.catalogue.domain.CatalogueException;
import com.meterflow.catalogue.domain.PricingCalculationEngine;
import com.meterflow.catalogue.domain.PricingComponentModel;
import com.meterflow.catalogue.domain.PricingPlanEvaluationResult;
import com.meterflow.catalogue.domain.PricingPlanVersionModel;
import com.meterflow.catalogue.infrastructure.AggregationUsageAdapter;
import com.meterflow.catalogue.infrastructure.PricingPlanVersionStore;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationEntity;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationLineEntity;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationLineJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationTierAllocationEntity;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationTierAllocationJpaRepository;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.domain.CurrencyMismatchException;
import com.meterflow.shared.exception.MeterFlowException;
import io.micrometer.core.instrument.Timer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Orchestrates Phase 4 aggregation resolution, pricing pipeline execution,
 * immutable PostgreSQL calculation persistence, observability, and traceability APIs.
 */
@Service
public class PricingCalculationService implements PricingEngineApi {

    private final PricingPlanVersionStore versionStore;
    private final AggregationUsageAdapter aggregationAdapter;
    private final PricingCalculationEngine calculationEngine;
    private final PricingCalculationJpaRepository calculationRepository;
    private final PricingCalculationLineJpaRepository lineRepository;
    private final PricingCalculationTierAllocationJpaRepository tierAllocationRepository;
    private final CatalogueOrganizationContextResolver organizationContextResolver;
    private final AuditRecorder auditRecorder;
    private final ClockProvider clockProvider;
    private final PricingMetrics metrics;
    private final MeterFlowPricingProperties properties;

    public PricingCalculationService(
            PricingPlanVersionStore versionStore,
            AggregationUsageAdapter aggregationAdapter,
            PricingCalculationEngine calculationEngine,
            PricingCalculationJpaRepository calculationRepository,
            PricingCalculationLineJpaRepository lineRepository,
            PricingCalculationTierAllocationJpaRepository tierAllocationRepository,
            CatalogueOrganizationContextResolver organizationContextResolver,
            AuditRecorder auditRecorder,
            ClockProvider clockProvider,
            PricingMetrics metrics,
            MeterFlowPricingProperties properties
    ) {
        this.versionStore = versionStore;
        this.aggregationAdapter = aggregationAdapter;
        this.calculationEngine = calculationEngine;
        this.calculationRepository = calculationRepository;
        this.lineRepository = lineRepository;
        this.tierAllocationRepository = tierAllocationRepository;
        this.organizationContextResolver = organizationContextResolver;
        this.auditRecorder = auditRecorder;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
        this.properties = properties;
    }

    @Transactional
    public PricingCalculationTraceResponse triggerCalculation(
            String organizationHeader,
            CalculatePricingRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        PricingCalculationTraceResponse response = calculateAndRecord(
                tenant.organizationId(), tenant.actorUserId(), request);

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "PRICING_CALCULATION_COMPLETED",
                "PRICING_CALCULATION",
                response.calculationId(),
                Map.of(
                        "planVersionId", response.pricingPlanVersionId(),
                        "currency", response.currency().name(),
                        "lineCount", response.lines().size()
                ),
                clientIp
        ));

        return response;
    }

    @Override
    @Transactional
    public PricingCalculationTraceResponse calculateAndRecord(
            UUID organizationId,
            UUID actorUserId,
            CalculatePricingRequest request
    ) {
        Timer.Sample sample = metrics.startSample();
        try {
            PricingPlanEvaluationResult result = executeEvaluation(
                    organizationId, request, properties.allowDraftPreviewCalculation());
            Instant now = clockProvider.now();
            PricingCalculationEntity persisted = versionStore.persistCalculation(result, actorUserId, now);

            metrics.recordCalculationCompleted(result.currency());
            for (var line : result.lines()) {
                metrics.recordStrategyExecution(line.outcome().chargeType());
            }

            return loadTraceFromPersisted(persisted);
        } catch (MeterFlowException ex) {
            metrics.recordCalculationFailed(ex.getErrorCode().code());
            throw ex;
        } catch (RuntimeException ex) {
            metrics.recordCalculationFailed("INTERNAL_ERROR");
            throw ex;
        } finally {
            metrics.stopCalculationTimer(sample);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public PricingCalculationTraceResponse evaluateDryRun(
            UUID organizationId,
            CalculatePricingRequest request,
            boolean allowDraftPreview
    ) {
        Timer.Sample sample = metrics.startSample();
        try {
            PricingPlanEvaluationResult result = executeEvaluation(organizationId, request, allowDraftPreview);
            Instant now = clockProvider.now();
            List<PricingCalculationLineResponse> lines = result.lines().stream()
                    .map(holder -> toInMemoryLineResponse(holder.sortOrder(), holder.outcome()))
                    .toList();
            return new PricingCalculationTraceResponse(
                    UuidV7Generator.next(),
                    result.organizationId(),
                    result.customerId(),
                    result.pricingPlanId(),
                    result.pricingPlanVersionId(),
                    result.planCode(),
                    result.planName(),
                    result.versionNumber(),
                    result.currency(),
                    result.pricingPeriod().granularity(),
                    result.pricingPeriod().windowStart(),
                    result.pricingPeriod().windowEnd(),
                    result.subtotalBeforeCommitment().amount(),
                    result.planMinimumCommitmentAmount(),
                    result.commitmentTopUpAmount().amount(),
                    result.preRoundingTotal(),
                    result.finalTotalAmount().amount(),
                    result.roundingMode(),
                    now,
                    result.traceSummary(),
                    lines
            );
        } catch (MeterFlowException ex) {
            metrics.recordCalculationFailed(ex.getErrorCode().code());
            throw ex;
        } finally {
            metrics.stopCalculationTimer(sample);
        }
    }

    @Transactional(readOnly = true)
    public PagedResponse<PricingCalculationSummaryResponse> listCalculations(
            String organizationHeader,
            UUID customerId,
            UUID pricingPlanVersionId,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<PricingCalculationEntity> rows = calculationRepository.searchCalculations(
                tenant.organizationId(), customerId, pricingPlanVersionId, pageable);
        return PagedResponse.from(rows.map(this::toSummaryResponse));
    }

    @Transactional(readOnly = true)
    public PricingCalculationSummaryResponse getCalculation(String organizationHeader, UUID calculationId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        PricingCalculationEntity entity = calculationRepository
                .findByIdAndOrganizationId(calculationId, tenant.organizationId())
                .orElseThrow(() -> new CatalogueException(
                        CatalogueErrorCode.PRICING_CALCULATION_NOT_FOUND,
                        "Pricing calculation not found."
                ));
        return toSummaryResponse(entity);
    }

    @Transactional(readOnly = true)
    public PricingCalculationTraceResponse getCalculationTrace(String organizationHeader, UUID calculationId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        PricingCalculationEntity entity = calculationRepository
                .findByIdAndOrganizationId(calculationId, tenant.organizationId())
                .orElseThrow(() -> new CatalogueException(
                        CatalogueErrorCode.PRICING_CALCULATION_NOT_FOUND,
                        "Pricing calculation not found."
                ));
        return loadTraceFromPersisted(entity);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PricingCalculationTraceResponse> findCalculationTrace(UUID organizationId, UUID calculationId) {
        if (organizationId == null || calculationId == null) {
            return Optional.empty();
        }
        return calculationRepository.findByIdAndOrganizationId(calculationId, organizationId)
                .map(this::loadTraceFromPersisted);
    }

    private PricingPlanEvaluationResult executeEvaluation(
            UUID organizationId,
            CalculatePricingRequest request,
            boolean allowDraftPreview
    ) {
        PricingPeriod period;
        try {
            period = new PricingPeriod(request.granularity(), request.windowStart(), request.windowEnd());
        } catch (IllegalArgumentException ex) {
            throw new CatalogueException(CatalogueErrorCode.INVALID_PRICING_CONFIGURATION, ex.getMessage());
        }

        PricingPlanVersionModel version = versionStore.loadPlanVersion(
                organizationId, request.pricingPlanVersionId());

        if (request.expectedCurrency() != null && request.expectedCurrency() != version.currency()) {
            throw new CurrencyMismatchException(version.currency(), request.expectedCurrency());
        }

        Map<UUID, UUID> aggByCompId = request.aggregationIdsByComponentId() != null
                ? request.aggregationIdsByComponentId()
                : Map.of();
        Map<UUID, UUID> aggByMetricId = request.aggregationIdsByMetricId() != null
                ? request.aggregationIdsByMetricId()
                : Map.of();

        Map<UUID, ResolvedUsageInput> usageByComponentId = new LinkedHashMap<>();
        for (PricingComponentModel component : version.components()) {
            UUID explicitAggId = aggByCompId.get(component.id());
            if (explicitAggId == null && component.metricId() != null) {
                explicitAggId = aggByMetricId.get(component.metricId());
            }
            ResolvedUsageInput resolved = aggregationAdapter.resolveComponentUsage(
                    organizationId, request.customerId(), component, period, explicitAggId);
            if (resolved != null) {
                usageByComponentId.put(component.id(), resolved);
            }
        }

        return calculationEngine.calculate(
                version, request.customerId(), period, usageByComponentId, allowDraftPreview);
    }

    private PricingCalculationTraceResponse loadTraceFromPersisted(PricingCalculationEntity header) {
        List<PricingCalculationLineEntity> lineEntities =
                lineRepository.findByPricingCalculationIdOrderBySortOrderAsc(header.getId());
        List<UUID> lineIds = lineEntities.stream().map(PricingCalculationLineEntity::getId).toList();

        Map<UUID, List<TierAllocationTrace>> tiersByLineId = lineIds.isEmpty()
                ? Map.of()
                : tierAllocationRepository.findByPricingCalculationLineIdInOrderByTierIndexAsc(lineIds).stream()
                        .collect(Collectors.groupingBy(
                                PricingCalculationTierAllocationEntity::getPricingCalculationLineId,
                                Collectors.mapping(t -> new TierAllocationTrace(
                                        t.getTierIndex(),
                                        t.getLowerBound(),
                                        t.getUpperBound(),
                                        t.getUnitPrice(),
                                        t.getFlatFee(),
                                        t.getAllocatedQuantity(),
                                        t.getTierAmount(),
                                        t.isSelected()
                                ), Collectors.toList())
                        ));

        List<PricingCalculationLineResponse> lineResponses = lineEntities.stream()
                .map(line -> new PricingCalculationLineResponse(
                        line.getId(),
                        line.getPricingComponentId(),
                        line.getSortOrder(),
                        line.getComponentNameSnapshot(),
                        line.getChargeType(),
                        line.getMetricId(),
                        line.getMetricCode(),
                        line.getAggregationId(),
                        line.getAggregationRevision(),
                        line.getOriginalQuantity(),
                        line.getFreeAllowanceQuantity(),
                        line.getConsumedAllowanceQuantity(),
                        line.getBillableQuantity(),
                        line.getUnitPrice(),
                        line.getPackageSize(),
                        line.getPackageRoundingPolicy(),
                        line.getPackagesCharged(),
                        tiersByLineId.getOrDefault(line.getId(), List.of()),
                        line.getMinimumCommitmentAmount(),
                        line.getCommitmentTopUpAmount(),
                        line.getPreRoundingAmount(),
                        line.getFinalAmount(),
                        line.getCurrency(),
                        line.getRoundingMode(),
                        line.getTracePayload()
                ))
                .toList();

        return new PricingCalculationTraceResponse(
                header.getId(),
                header.getOrganizationId(),
                header.getCustomerId(),
                header.getPricingPlanId(),
                header.getPricingPlanVersionId(),
                header.getPlanCodeSnapshot(),
                header.getPlanNameSnapshot(),
                header.getPlanVersionNumberSnapshot(),
                header.getCurrency(),
                header.getGranularity(),
                header.getWindowStart(),
                header.getWindowEnd(),
                header.getSubtotalBeforeCommitment(),
                header.getMinimumCommitmentAmount(),
                header.getCommitmentTopUpAmount(),
                header.getPreRoundingTotal(),
                header.getFinalTotalAmount(),
                header.getRoundingMode(),
                header.getCalculatedAt(),
                header.getTraceSummary(),
                lineResponses
        );
    }

    private PricingCalculationLineResponse toInMemoryLineResponse(int sortOrder, ChargeCalculationOutcome line) {
        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("formulaSummary", line.formulaSummary());
        trace.put("roundingMode", line.roundingMode());
        trace.put("details", line.extraDetails());

        return new PricingCalculationLineResponse(
                null,
                line.componentId(),
                sortOrder,
                line.componentName(),
                line.chargeType(),
                line.metricId(),
                line.metricCode(),
                line.aggregationId(),
                line.aggregationRevision(),
                line.originalQuantity(),
                line.freeAllowanceQuantity(),
                line.consumedAllowanceQuantity(),
                line.billableQuantity(),
                line.appliedUnitPrice(),
                line.packageSize(),
                line.packageRoundingPolicy(),
                line.packagesCharged(),
                line.tierAllocations(),
                line.minimumCommitmentAmount(),
                line.commitmentTopUpAmount(),
                line.preRoundingAmount(),
                line.finalAmount().amount(),
                line.finalAmount().currency(),
                line.roundingMode(),
                Collections.unmodifiableMap(trace)
        );
    }

    private PricingCalculationSummaryResponse toSummaryResponse(PricingCalculationEntity header) {
        return new PricingCalculationSummaryResponse(
                header.getId(),
                header.getOrganizationId(),
                header.getCustomerId(),
                header.getPricingPlanId(),
                header.getPricingPlanVersionId(),
                header.getPlanCodeSnapshot(),
                header.getPlanVersionNumberSnapshot(),
                header.getCurrency(),
                header.getGranularity(),
                header.getWindowStart(),
                header.getWindowEnd(),
                header.getSubtotalBeforeCommitment(),
                header.getMinimumCommitmentAmount(),
                header.getCommitmentTopUpAmount(),
                header.getFinalTotalAmount(),
                header.getRoundingMode(),
                header.getCalculatedAt()
        );
    }
}
