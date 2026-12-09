package com.meterflow.simulation.application;

import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.CalculatePricingRequest;
import com.meterflow.catalogue.api.PlanCatalogueQueryApi;
import com.meterflow.catalogue.api.PricingCalculationLineResponse;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingEngineApi;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.invoicing.api.InvoiceLineResponse;
import com.meterflow.invoicing.api.InvoiceLineType;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.api.InvoiceTaxLineResponse;
import com.meterflow.invoicing.api.InvoiceTraceResponse;
import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxEstimateResponse;
import com.meterflow.invoicing.api.TaxEstimationApi;
import com.meterflow.invoicing.api.TaxableLineInput;
import com.meterflow.metering.api.MetricCatalogueApi;
import com.meterflow.metering.api.MetricResponse;
import com.meterflow.metering.api.UsageAggregationQueryApi;
import com.meterflow.metering.api.UsageAggregationResponse;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import com.meterflow.shared.exception.MeterFlowException;
import com.meterflow.simulation.api.CreatePricingSimulationRequest;
import com.meterflow.simulation.api.PricingSimulationQueryApi;
import com.meterflow.simulation.api.PricingSimulationResponse;
import com.meterflow.simulation.api.SimulationComparisonBasis;
import com.meterflow.simulation.api.SimulationStatus;
import com.meterflow.simulation.domain.PricingRuleExplainer;
import com.meterflow.simulation.domain.SimulationComparisonCalculator;
import com.meterflow.simulation.domain.SimulationComparisonCalculator.BucketBreakdown;
import com.meterflow.simulation.domain.SimulationComparisonCalculator.ComparisonDelta;
import com.meterflow.simulation.domain.SimulationErrorCode;
import com.meterflow.simulation.domain.SimulationException;
import com.meterflow.simulation.infrastructure.persistence.PricingSimulationEntity;
import com.meterflow.simulation.infrastructure.persistence.PricingSimulationJpaRepository;
import com.meterflow.simulation.infrastructure.persistence.PricingSimulationLineEntity;
import com.meterflow.simulation.infrastructure.persistence.PricingSimulationLineJpaRepository;
import com.meterflow.subscription.api.SubscriptionPeriodResponse;
import com.meterflow.subscription.api.SubscriptionQueryApi;
import com.meterflow.subscription.api.SubscriptionResponse;
import io.micrometer.core.instrument.Timer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Orchestrates read-only historical pricing plan simulations by reading persisted Phase 4 usage aggregations
 * and Phase 7 finalized invoice snapshots, evaluating alternative immutable plan versions via Phase 5
 * {@link PricingEngineApi#evaluateDryRun}, and storing explainable audit simulations without mutating any billing records.
 */
@Service
public class PricingSimulationService implements PricingSimulationQueryApi {

    private static final String BUCKET_PLAN_MIN_COMMITMENT = "COMMITMENT:PLAN_MINIMUM";

    private final SimulationOrganizationContextResolver contextResolver;
    private final MeterFlowSimulationProperties properties;
    private final ClockProvider clockProvider;
    private final AuditRecorder auditRecorder;
    private final InvoiceQueryApi invoiceQueryApi;
    private final SubscriptionQueryApi subscriptionQueryApi;
    private final PlanCatalogueQueryApi planCatalogueQueryApi;
    private final PricingEngineApi pricingEngineApi;
    private final UsageAggregationQueryApi aggregationQueryApi;
    private final MetricCatalogueApi metricCatalogueApi;
    private final TaxEstimationApi taxEstimationApi;
    private final SimulationComparisonCalculator comparisonCalculator;
    private final PricingRuleExplainer ruleExplainer;
    private final PricingSimulationJpaRepository simulationRepository;
    private final PricingSimulationLineJpaRepository simulationLineRepository;
    private final SimulationMetrics simulationMetrics;

    public PricingSimulationService(
            SimulationOrganizationContextResolver contextResolver,
            MeterFlowSimulationProperties properties,
            ClockProvider clockProvider,
            AuditRecorder auditRecorder,
            InvoiceQueryApi invoiceQueryApi,
            SubscriptionQueryApi subscriptionQueryApi,
            PlanCatalogueQueryApi planCatalogueQueryApi,
            PricingEngineApi pricingEngineApi,
            UsageAggregationQueryApi aggregationQueryApi,
            MetricCatalogueApi metricCatalogueApi,
            TaxEstimationApi taxEstimationApi,
            SimulationComparisonCalculator comparisonCalculator,
            PricingRuleExplainer ruleExplainer,
            PricingSimulationJpaRepository simulationRepository,
            PricingSimulationLineJpaRepository simulationLineRepository,
            SimulationMetrics simulationMetrics
    ) {
        this.contextResolver = contextResolver;
        this.properties = properties;
        this.clockProvider = clockProvider;
        this.auditRecorder = auditRecorder;
        this.invoiceQueryApi = invoiceQueryApi;
        this.subscriptionQueryApi = subscriptionQueryApi;
        this.planCatalogueQueryApi = planCatalogueQueryApi;
        this.pricingEngineApi = pricingEngineApi;
        this.aggregationQueryApi = aggregationQueryApi;
        this.metricCatalogueApi = metricCatalogueApi;
        this.taxEstimationApi = taxEstimationApi;
        this.comparisonCalculator = comparisonCalculator;
        this.ruleExplainer = ruleExplainer;
        this.simulationRepository = simulationRepository;
        this.simulationLineRepository = simulationLineRepository;
        this.simulationMetrics = simulationMetrics;
    }

    @Transactional
    public PricingSimulationResponse createSimulation(
            String organizationHeader,
            CreatePricingSimulationRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(organizationHeader, OrganizationPermission.BILLING_MANAGE);
        simulationMetrics.recordCreated();
        Timer.Sample sample = simulationMetrics.startSample();
        try {
            PricingSimulationResponse result = executeSimulation(tenant, request, null, clientIp);
            simulationMetrics.recordCompleted();
            return result;
        } catch (RuntimeException ex) {
            simulationMetrics.recordFailed();
            throw ex;
        } finally {
            simulationMetrics.stopDurationTimer(sample);
        }
    }

    @Transactional
    public PricingSimulationResponse rerunSimulation(
            String organizationHeader,
            UUID simulationId,
            String notesOverride,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(organizationHeader, OrganizationPermission.BILLING_MANAGE);
        PricingSimulationEntity parent = simulationRepository.findByIdAndOrganizationId(simulationId, tenant.organizationId())
                .orElseThrow(() -> new SimulationException(
                        SimulationErrorCode.SIMULATION_NOT_FOUND,
                        "Pricing simulation '" + simulationId + "' was not found in organization."
                ));

        String effectiveNotes = (notesOverride != null && !notesOverride.isBlank())
                ? notesOverride.trim()
                : parent.getNotes();
        CreatePricingSimulationRequest rerunRequest = new CreatePricingSimulationRequest(
                parent.getCustomerId(),
                parent.getSubscriptionId(),
                parent.getSubscriptionPeriodId(),
                parent.getOriginalInvoiceId(),
                parent.getAlternativePlanId(),
                parent.getAlternativePlanVersionId(),
                parent.getBillingPeriodStart(),
                parent.getBillingPeriodEnd(),
                parent.getGranularity(),
                parent.isTaxComparable(),
                effectiveNotes
        );

        simulationMetrics.recordCreated();
        Timer.Sample sample = simulationMetrics.startSample();
        try {
            PricingSimulationResponse result = executeSimulation(tenant, rerunRequest, parent.getId(), clientIp);
            simulationMetrics.recordCompleted();
            return result;
        } catch (RuntimeException ex) {
            simulationMetrics.recordFailed();
            throw ex;
        } finally {
            simulationMetrics.stopDurationTimer(sample);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PricingSimulationResponse> findSimulation(UUID organizationId, UUID simulationId) {
        return simulationRepository.findByIdAndOrganizationId(simulationId, organizationId)
                .map(entity -> SimulationMapper.toResponse(
                        entity,
                        simulationLineRepository.findBySimulationIdOrderByLineNumberAsc(entity.getId())
                ));
    }

    @Transactional(readOnly = true)
    public PricingSimulationResponse getSimulation(String organizationHeader, UUID simulationId) {
        var tenant = contextResolver.resolveAndAuthorize(organizationHeader, OrganizationPermission.BILLING_MANAGE);
        PricingSimulationEntity entity = simulationRepository.findByIdAndOrganizationId(simulationId, tenant.organizationId())
                .orElseThrow(() -> new SimulationException(
                        SimulationErrorCode.SIMULATION_NOT_FOUND,
                        "Pricing simulation '" + simulationId + "' was not found in organization."
                ));
        List<PricingSimulationLineEntity> lines =
                simulationLineRepository.findBySimulationIdOrderByLineNumberAsc(entity.getId());
        return SimulationMapper.toResponse(entity, lines);
    }

    @Transactional(readOnly = true)
    public PagedResponse<PricingSimulationResponse> listSimulations(
            String organizationHeader,
            UUID customerId,
            UUID originalInvoiceId,
            UUID alternativePlanVersionId,
            SimulationStatus status,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(organizationHeader, OrganizationPermission.BILLING_MANAGE);
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.max(1, Math.min(size, properties.maxHistoryPageSize()));
        Page<PricingSimulationEntity> results = simulationRepository.searchSimulations(
                tenant.organizationId(),
                customerId,
                originalInvoiceId,
                alternativePlanVersionId,
                status,
                PageRequest.of(boundedPage, boundedSize)
        );
        Page<PricingSimulationResponse> mapped = results.map(entity -> SimulationMapper.toResponse(
                entity,
                simulationLineRepository.findBySimulationIdOrderByLineNumberAsc(entity.getId())
        ));
        return PagedResponse.from(mapped);
    }

    private PricingSimulationResponse executeSimulation(
            SimulationOrganizationContextResolver.AuthorizedTenant tenant,
            CreatePricingSimulationRequest request,
            UUID parentSimulationId,
            String clientIp
    ) {
        UUID orgId = tenant.organizationId();
        Instant now = clockProvider.now();

        PricingPlanVersionResponse alternativeVersion = resolveValidatedAlternativeVersion(orgId, request);
        BaselineContext baseline = resolveBaselineContext(orgId, request, alternativeVersion);

        if (!baseline.currency().equals(alternativeVersion.currency())) {
            throw new SimulationException(
                    SimulationErrorCode.CURRENCY_MISMATCH,
                    "Historical baseline currency " + baseline.currency()
                            + " does not match alternative pricing plan version currency " + alternativeVersion.currency() + "."
            );
        }

        AggregationResolution aggResolution = resolveHistoricalAggregations(
                orgId,
                baseline,
                alternativeVersion
        );

        CalculatePricingRequest altCalcRequest = new CalculatePricingRequest(
                baseline.customerId(),
                alternativeVersion.id(),
                baseline.granularity(),
                baseline.periodStart(),
                baseline.periodEnd(),
                baseline.currency(),
                aggResolution.aggregationIdsByMetricId(),
                Map.of()
        );

        PricingCalculationTraceResponse simulatedTrace;
        try {
            simulatedTrace = pricingEngineApi.evaluateDryRun(
                    orgId,
                    altCalcRequest,
                    properties.allowDraftAlternativeVersions()
            );
        } catch (MeterFlowException ex) {
            if ("USAGE_AGGREGATION_NOT_FOUND".equals(ex.getErrorCode().code())) {
                throw new SimulationException(SimulationErrorCode.MISSING_HISTORICAL_AGGREGATION, ex.getMessage());
            }
            throw ex;
        }

        BucketBreakdown simulatedBuckets = comparisonCalculator.summarizeFromTrace(simulatedTrace, baseline.currency());

        boolean wantTaxComparison = request.includeTaxComparison() == null || request.includeTaxComparison();
        TaxComparisonResult taxComparison = evaluateTaxComparison(
                orgId,
                baseline,
                alternativeVersion,
                simulatedTrace,
                simulatedBuckets,
                wantTaxComparison
        );

        Money originalComparableTotal = baseline.buckets().subtotalAmount()
                .add(taxComparison.taxComparable() ? taxComparison.originalComparableTax() : Money.zero(baseline.currency()));
        Money simulatedComparableTotal = simulatedBuckets.subtotalAmount()
                .add(taxComparison.taxComparable() ? taxComparison.simulatedTax() : Money.zero(baseline.currency()));

        ComparisonDelta overallDelta = comparisonCalculator.computeDelta(originalComparableTotal, simulatedComparableTotal);

        UUID simulationId = UuidV7Generator.next();
        LineComparisonBundle lineBundle = buildComparisonLines(
                simulationId,
                orgId,
                baseline,
                alternativeVersion,
                simulatedTrace,
                aggResolution
        );

        Map<String, Object> explanationSummary = buildExplanationSummary(
                baseline,
                alternativeVersion,
                taxComparison,
                aggResolution,
                lineBundle.topDrivers()
        );

        PricingSimulationEntity entity = new PricingSimulationEntity(
                simulationId,
                orgId,
                baseline.customerId(),
                baseline.subscriptionId(),
                baseline.subscriptionPeriodId(),
                baseline.originalInvoiceId(),
                parentSimulationId,
                baseline.periodStart(),
                baseline.periodEnd(),
                baseline.granularity(),
                baseline.originalPlanId(),
                baseline.originalPlanVersionId(),
                alternativeVersion.pricingPlanId(),
                alternativeVersion.id(),
                baseline.currency(),
                taxComparison.comparisonBasis(),
                taxComparison.taxComparable(),
                aggResolution.revisionDriftDetected(),
                aggResolution.sourceAggregationRevisions(),
                baseline.buckets().usageAmount().amount(),
                baseline.buckets().recurringAmount().amount(),
                baseline.buckets().subtotalAmount().amount(),
                taxComparison.originalComparableTax().amount(),
                baseline.buckets().excludedProrationAmount().amount(),
                baseline.originalInvoiceGrandTotal(),
                simulatedBuckets.usageAmount().amount(),
                simulatedBuckets.recurringAmount().amount(),
                simulatedBuckets.subtotalAmount().amount(),
                taxComparison.simulatedTax().amount(),
                simulatedComparableTotal.amount(),
                overallDelta.differenceAmount().amount(),
                overallDelta.differencePercentage(),
                properties.engineVersion(),
                SimulationStatus.COMPLETED,
                null,
                explanationSummary,
                trimToNull(request.notes()),
                tenant.actorUserId(),
                truncate(tenant.actorEmail(), 120),
                now,
                clockProvider.now()
        );

        simulationRepository.save(entity);
        simulationLineRepository.saveAll(lineBundle.entities());

        Map<String, Object> auditMetadata = new LinkedHashMap<>();
        auditMetadata.put("simulationId", simulationId.toString());
        auditMetadata.put("customerId", baseline.customerId().toString());
        if (baseline.originalInvoiceId() != null) {
            auditMetadata.put("originalInvoiceId", baseline.originalInvoiceId().toString());
        }
        if (parentSimulationId != null) {
            auditMetadata.put("parentSimulationId", parentSimulationId.toString());
        }
        auditMetadata.put("alternativePlanVersionId", alternativeVersion.id().toString());
        auditMetadata.put("comparisonBasis", taxComparison.comparisonBasis().name());
        auditMetadata.put("differenceAmount", overallDelta.differenceAmount().amount().toPlainString());
        auditMetadata.put("currency", baseline.currency().name());
        auditMetadata.put("revisionDriftDetected", aggResolution.revisionDriftDetected());

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                orgId,
                parentSimulationId == null ? "PRICING_SIMULATION_CREATED" : "PRICING_SIMULATION_RERUN",
                "PRICING_SIMULATION",
                simulationId,
                auditMetadata,
                clientIp
        ));

        return SimulationMapper.toResponse(entity, lineBundle.entities());
    }

    private PricingPlanVersionResponse resolveValidatedAlternativeVersion(
            UUID orgId,
            CreatePricingSimulationRequest request
    ) {
        PricingPlanVersionResponse altVersion = planCatalogueQueryApi
                .findPlanVersion(orgId, request.alternativePricingPlanVersionId())
                .orElseThrow(() -> new SimulationException(
                        SimulationErrorCode.PLAN_VERSION_NOT_FOUND,
                        "Alternative pricing plan version '" + request.alternativePricingPlanVersionId()
                                + "' was not found in organization."
                ));

        if (request.alternativePricingPlanId() != null
                && !request.alternativePricingPlanId().equals(altVersion.pricingPlanId())) {
            throw new SimulationException(
                    SimulationErrorCode.CANDIDATE_PLAN_MISMATCH,
                    "Specified alternativePricingPlanId '" + request.alternativePricingPlanId()
                            + "' does not match plan version's owning plan '" + altVersion.pricingPlanId() + "'."
            );
        }

        if (altVersion.status() == PricingPlanVersionStatus.DRAFT && !properties.allowDraftAlternativeVersions()) {
            throw new SimulationException(
                    SimulationErrorCode.CANDIDATE_VERSION_NOT_IMMUTABLE,
                    "Alternative pricing plan version '" + altVersion.id()
                            + "' is DRAFT; only immutable PUBLISHED or ARCHIVED versions can be simulated."
            );
        }

        return altVersion;
    }

    private BaselineContext resolveBaselineContext(
            UUID orgId,
            CreatePricingSimulationRequest request,
            PricingPlanVersionResponse alternativeVersion
    ) {
        if (request.originalInvoiceId() != null) {
            InvoiceTraceResponse trace = invoiceQueryApi.findInvoiceTrace(orgId, request.originalInvoiceId())
                    .orElseThrow(() -> new SimulationException(
                            SimulationErrorCode.INVOICE_NOT_FOUND,
                            "Original invoice '" + request.originalInvoiceId() + "' was not found in organization."
                    ));
            return buildInvoiceBaselineContext(orgId, request, trace);
        }

        if (request.subscriptionPeriodId() != null) {
            SubscriptionPeriodResponse period = subscriptionQueryApi.findPeriod(orgId, request.subscriptionPeriodId())
                    .orElseThrow(() -> new SimulationException(
                            SimulationErrorCode.PERIOD_NOT_FOUND,
                            "Subscription billing period '" + request.subscriptionPeriodId() + "' was not found."
                    ));
            SubscriptionResponse sub = subscriptionQueryApi.findSubscription(orgId, period.subscriptionId())
                    .orElseThrow(() -> new SimulationException(
                            SimulationErrorCode.SUBSCRIPTION_NOT_FOUND,
                            "Subscription '" + period.subscriptionId() + "' was not found."
                    ));
            validateSelectorMatch("customerId", request.customerId(), sub.customerId());
            validateSelectorMatch("subscriptionId", request.subscriptionId(), sub.id());

            Optional<InvoiceResponse> finalized = invoiceQueryApi.findFinalizedInvoiceForPeriod(orgId, period.id());
            if (finalized.isPresent()) {
                InvoiceTraceResponse trace = invoiceQueryApi.findInvoiceTrace(orgId, finalized.get().id())
                        .orElseThrow(() -> new SimulationException(
                                SimulationErrorCode.INVOICE_NOT_FOUND,
                                "Trace for finalized invoice '" + finalized.get().id() + "' could not be loaded."
                        ));
                return buildInvoiceBaselineContext(orgId, request, trace);
            }

            WindowGranularity granularity = request.granularity() != null ? request.granularity() : WindowGranularity.MONTHLY;
            PricingPlanVersionResponse origVersion = planCatalogueQueryApi
                    .findPlanVersion(orgId, period.pricingPlanVersionId())
                    .orElse(null);

            PricingCalculationTraceResponse baselineTrace = evaluateOptionalBaselineDryRun(
                    orgId,
                    sub.customerId(),
                    period.pricingPlanVersionId(),
                    granularity,
                    period.periodStart(),
                    period.periodEnd(),
                    sub.currency()
            );
            BucketBreakdown buckets = comparisonCalculator.summarizeFromTrace(baselineTrace, sub.currency());
            return new BaselineContext(
                    sub.customerId(),
                    sub.id(),
                    period.id(),
                    null,
                    period.periodStart(),
                    period.periodEnd(),
                    granularity,
                    sub.pricingPlanId(),
                    period.pricingPlanVersionId(),
                    origVersion,
                    sub.currency(),
                    null,
                    baselineTrace,
                    buckets,
                    Money.zero(sub.currency()),
                    null
            );
        }

        if (request.customerId() == null || request.windowStart() == null || request.windowEnd() == null) {
            throw new SimulationException(
                    SimulationErrorCode.INVALID_HISTORICAL_WINDOW,
                    "Provide originalInvoiceId, subscriptionPeriodId, or (customerId + windowStart + windowEnd)."
            );
        }
        if (!request.windowEnd().isAfter(request.windowStart())) {
            throw new SimulationException(
                    SimulationErrorCode.INVALID_HISTORICAL_WINDOW,
                    "windowEnd must be strictly after windowStart."
            );
        }

        WindowGranularity granularity = request.granularity() != null ? request.granularity() : WindowGranularity.MONTHLY;
        SubscriptionResponse sub = null;
        if (request.subscriptionId() != null) {
            sub = subscriptionQueryApi.findSubscription(orgId, request.subscriptionId())
                    .orElseThrow(() -> new SimulationException(
                            SimulationErrorCode.SUBSCRIPTION_NOT_FOUND,
                            "Subscription '" + request.subscriptionId() + "' was not found."
                    ));
            validateSelectorMatch("customerId", request.customerId(), sub.customerId());
        }

        CurrencyCode currency = sub != null ? sub.currency() : alternativeVersion.currency();
        PricingPlanVersionResponse origVersion = (sub != null && sub.pricingPlanVersionId() != null)
                ? planCatalogueQueryApi.findPlanVersion(orgId, sub.pricingPlanVersionId()).orElse(null)
                : null;
        PricingCalculationTraceResponse baselineTrace = (sub != null && sub.pricingPlanVersionId() != null)
                ? evaluateOptionalBaselineDryRun(
                        orgId,
                        request.customerId(),
                        sub.pricingPlanVersionId(),
                        granularity,
                        request.windowStart(),
                        request.windowEnd(),
                        currency
                )
                : null;
        BucketBreakdown buckets = comparisonCalculator.summarizeFromTrace(baselineTrace, currency);
        return new BaselineContext(
                request.customerId(),
                sub != null ? sub.id() : null,
                null,
                null,
                request.windowStart(),
                request.windowEnd(),
                granularity,
                sub != null ? sub.pricingPlanId() : null,
                sub != null ? sub.pricingPlanVersionId() : null,
                origVersion,
                currency,
                null,
                baselineTrace,
                buckets,
                Money.zero(currency),
                null
        );
    }

    private BaselineContext buildInvoiceBaselineContext(
            UUID orgId,
            CreatePricingSimulationRequest request,
            InvoiceTraceResponse trace
    ) {
        InvoiceResponse inv = trace.invoice();
        if (inv.status() != InvoiceStatus.FINALIZED) {
            throw new SimulationException(
                    SimulationErrorCode.INVOICE_NOT_FINALIZED,
                    "Original invoice '" + inv.id() + "' has status " + inv.status()
                            + "; only FINALIZED invoices can be used as comparison baselines."
            );
        }
        validateSelectorMatch("customerId", request.customerId(), inv.customerId());
        validateSelectorMatch("subscriptionId", request.subscriptionId(), inv.subscriptionId());
        validateSelectorMatch("subscriptionPeriodId", request.subscriptionPeriodId(), inv.subscriptionPeriodId());

        if (request.windowStart() != null && !request.windowStart().equals(inv.billingPeriodStart())) {
            throw new SimulationException(
                    SimulationErrorCode.INVALID_HISTORICAL_WINDOW,
                    "Specified windowStart does not match original invoice billingPeriodStart."
            );
        }
        if (request.windowEnd() != null && !request.windowEnd().equals(inv.billingPeriodEnd())) {
            throw new SimulationException(
                    SimulationErrorCode.INVALID_HISTORICAL_WINDOW,
                    "Specified windowEnd does not match original invoice billingPeriodEnd."
            );
        }

        WindowGranularity traceGranularity = (trace.pricingCalculationTrace() != null
                && trace.pricingCalculationTrace().granularity() != null)
                ? trace.pricingCalculationTrace().granularity()
                : null;
        if (request.granularity() != null && traceGranularity != null
                && request.granularity() != traceGranularity) {
            throw new SimulationException(
                    SimulationErrorCode.INVALID_HISTORICAL_WINDOW,
                    "Requested granularity " + request.granularity()
                            + " does not match invoice pricing trace granularity " + traceGranularity + "."
            );
        }
        WindowGranularity granularity = request.granularity() != null
                ? request.granularity()
                : (traceGranularity != null ? traceGranularity : WindowGranularity.MONTHLY);

        PricingPlanVersionResponse origVersion = inv.pricingPlanVersionId() != null
                ? planCatalogueQueryApi.findPlanVersion(orgId, inv.pricingPlanVersionId()).orElse(null)
                : null;

        BucketBreakdown buckets = comparisonCalculator.summarizeFromInvoiceLines(trace.lines(), inv.currency());
        Money originalTax = Money.ofNonNegative(
                inv.taxTotalAmount() != null ? inv.taxTotalAmount() : BigDecimal.ZERO,
                inv.currency()
        );
        return new BaselineContext(
                inv.customerId(),
                inv.subscriptionId(),
                inv.subscriptionPeriodId(),
                inv.id(),
                inv.billingPeriodStart(),
                inv.billingPeriodEnd(),
                granularity,
                inv.pricingPlanId(),
                inv.pricingPlanVersionId(),
                origVersion,
                inv.currency(),
                trace,
                trace.pricingCalculationTrace(),
                buckets,
                originalTax,
                inv.grandTotalAmount()
        );
    }

    private PricingCalculationTraceResponse evaluateOptionalBaselineDryRun(
            UUID orgId,
            UUID customerId,
            UUID pricingPlanVersionId,
            WindowGranularity granularity,
            Instant start,
            Instant end,
            CurrencyCode currency
    ) {
        try {
            return pricingEngineApi.evaluateDryRun(
                    orgId,
                    new CalculatePricingRequest(
                            customerId,
                            pricingPlanVersionId,
                            granularity,
                            start,
                            end,
                            currency,
                            Map.of(),
                            Map.of()
                    ),
                    true
            );
        } catch (MeterFlowException ex) {
            if ("USAGE_AGGREGATION_NOT_FOUND".equals(ex.getErrorCode().code())) {
                return null;
            }
            throw ex;
        }
    }

    private AggregationResolution resolveHistoricalAggregations(
            UUID orgId,
            BaselineContext baseline,
            PricingPlanVersionResponse alternativeVersion
    ) {
        Map<UUID, Long> originalRevisionsByMetric = new LinkedHashMap<>();
        Map<UUID, UUID> originalAggIdsByMetric = new LinkedHashMap<>();
        Map<UUID, String> metricNamesById = new LinkedHashMap<>();
        Map<UUID, String> metricCodesById = new LinkedHashMap<>();

        if (baseline.originalInvoiceTrace() != null) {
            for (InvoiceLineResponse line : baseline.originalInvoiceTrace().lines()) {
                if (line.metricId() != null) {
                    if (line.usageAggregationRevision() != null) {
                        originalRevisionsByMetric.putIfAbsent(line.metricId(), line.usageAggregationRevision());
                    }
                    if (line.usageAggregationId() != null) {
                        originalAggIdsByMetric.putIfAbsent(line.metricId(), line.usageAggregationId());
                    }
                    if (line.metricCode() != null) {
                        metricCodesById.putIfAbsent(line.metricId(), line.metricCode());
                    }
                }
            }
        }
        if (baseline.originalCalcTrace() != null) {
            for (PricingCalculationLineResponse line : baseline.originalCalcTrace().lines()) {
                if (line.metricId() != null) {
                    if (line.aggregationRevision() != null) {
                        originalRevisionsByMetric.putIfAbsent(line.metricId(), line.aggregationRevision());
                    }
                    if (line.aggregationId() != null) {
                        originalAggIdsByMetric.putIfAbsent(line.metricId(), line.aggregationId());
                    }
                    if (line.metricCode() != null) {
                        metricCodesById.putIfAbsent(line.metricId(), line.metricCode());
                    }
                }
            }
        }

        Map<UUID, UsageAggregationResponse> aggregationsByMetric = new LinkedHashMap<>();
        Map<UUID, UUID> aggregationIdsByMetric = new LinkedHashMap<>();
        Map<String, Object> sourceRevisionsJson = new LinkedHashMap<>();
        boolean driftDetected = false;
        List<String> driftMetricCodes = new ArrayList<>();

        for (PricingComponentResponse component : alternativeVersion.components()) {
            String normalizedType = component.chargeType() == null ? "" : component.chargeType().trim().toUpperCase();
            if (BuiltInChargeTypes.FLAT_FEE.equals(normalizedType)
                    || (component.metricId() == null && (component.metricCode() == null || component.metricCode().isBlank()))) {
                continue;
            }

            MetricResponse metric = resolveMetric(orgId, component.metricId(), component.metricCode());
            UUID metricId = metric.id();
            metricNamesById.put(metricId, metric.name());
            metricCodesById.put(metricId, metric.code());

            Optional<UsageAggregationResponse> found = aggregationQueryApi.findAggregation(
                    orgId,
                    baseline.customerId(),
                    metricId,
                    baseline.granularity(),
                    baseline.periodStart(),
                    baseline.periodEnd()
            );

            UsageAggregationResponse aggregation = found.orElseThrow(() -> new SimulationException(
                    SimulationErrorCode.MISSING_HISTORICAL_AGGREGATION,
                    "Required Phase 4 usage aggregation missing for metric '" + metric.code()
                            + "' over window [" + baseline.periodStart() + ", " + baseline.periodEnd()
                            + ") with granularity " + baseline.granularity() + "."
            ));

            aggregationsByMetric.put(metricId, aggregation);
            aggregationIdsByMetric.put(metricId, aggregation.id());

            Long origRev = originalRevisionsByMetric.get(metricId);
            UUID origAggId = originalAggIdsByMetric.get(metricId);
            boolean metricDrifted = (origRev != null && !origRev.equals(aggregation.resultRevision()))
                    || (origAggId != null && !origAggId.equals(aggregation.id()));
            if (metricDrifted) {
                driftDetected = true;
                driftMetricCodes.add(metric.code());
            }

            Map<String, Object> revInfo = new LinkedHashMap<>();
            revInfo.put("metricId", metricId.toString());
            revInfo.put("metricCode", metric.code());
            revInfo.put("usageAggregationId", aggregation.id().toString());
            revInfo.put("originalAggregationRevision", origRev);
            revInfo.put("simulatedAggregationRevision", aggregation.resultRevision());
            revInfo.put("revisionDrift", metricDrifted);
            revInfo.put("aggregatedValue", aggregation.aggregatedValue() != null
                    ? aggregation.aggregatedValue().toPlainString() : "0");
            revInfo.put("eventCount", aggregation.eventCount());
            sourceRevisionsJson.put(metric.code(), revInfo);
        }

        // Enrich metadata for metrics that were in the baseline invoice but removed in the alternative plan
        for (UUID baselineMetricId : originalRevisionsByMetric.keySet()) {
            metricNamesById.computeIfAbsent(baselineMetricId, id ->
                    metricCatalogueApi.findByOrganizationAndId(orgId, id).map(MetricResponse::name).orElse(null));
            metricCodesById.computeIfAbsent(baselineMetricId, id ->
                    metricCatalogueApi.findByOrganizationAndId(orgId, id).map(MetricResponse::code).orElse(null));
        }

        return new AggregationResolution(
                aggregationsByMetric,
                aggregationIdsByMetric,
                originalRevisionsByMetric,
                metricNamesById,
                metricCodesById,
                sourceRevisionsJson,
                driftDetected,
                driftMetricCodes
        );
    }

    private MetricResponse resolveMetric(UUID orgId, UUID metricId, String metricCode) {
        if (metricId != null) {
            Optional<MetricResponse> byId = metricCatalogueApi.findByOrganizationAndId(orgId, metricId);
            if (byId.isPresent()) {
                return byId.get();
            }
        }
        if (metricCode != null && !metricCode.isBlank()) {
            Optional<MetricResponse> byCode = metricCatalogueApi.findActiveByOrganizationAndCode(orgId, metricCode.trim());
            if (byCode.isPresent()) {
                return byCode.get();
            }
        }
        throw new SimulationException(
                SimulationErrorCode.MISSING_HISTORICAL_AGGREGATION,
                "Candidate plan references unknown or unavailable metric ("
                        + (metricCode != null ? metricCode : metricId) + ")."
        );
    }

    private TaxComparisonResult evaluateTaxComparison(
            UUID orgId,
            BaselineContext baseline,
            PricingPlanVersionResponse alternativeVersion,
            PricingCalculationTraceResponse simulatedTrace,
            BucketBreakdown simulatedBuckets,
            boolean wantTaxComparison
    ) {
        CurrencyCode currency = baseline.currency();
        Money zero = Money.zero(currency);

        if (baseline.originalInvoiceTrace() == null) {
            return new TaxComparisonResult(
                    SimulationComparisonBasis.HISTORICAL_WINDOW_BASELINE,
                    false,
                    zero,
                    zero,
                    "No finalized invoice baseline present; comparison uses Phase 5 pre-tax Pricing Engine subtotals."
            );
        }

        InvoiceResponse inv = baseline.originalInvoiceTrace().invoice();
        boolean hasInclusiveTax = baseline.originalInvoiceTrace().taxLines().stream()
                .anyMatch(t -> t.calculationMode() == TaxCalculationMode.INCLUSIVE);
        boolean hasProrationOrDiscount = baseline.buckets().excludedProrationAmount().amount().compareTo(BigDecimal.ZERO) != 0
                || (inv.discountTotalAmount() != null && inv.discountTotalAmount().compareTo(BigDecimal.ZERO) != 0);

        if (!wantTaxComparison || hasInclusiveTax || hasProrationOrDiscount) {
            String reason = !wantTaxComparison
                    ? "Pre-tax comparison explicitly requested (includeTaxComparison=false)."
                    : (hasProrationOrDiscount
                            ? "Normalized to PRE_TAX_PRICING_ENGINE_EQUIVALENT because original invoice contained mid-cycle proration or discounts not present in full-period plan evaluation."
                            : "Normalized to PRE_TAX_PRICING_ENGINE_EQUIVALENT because original invoice applied INCLUSIVE tax rules.");
            return new TaxComparisonResult(
                    SimulationComparisonBasis.PRE_TAX_PRICING_ENGINE_EQUIVALENT,
                    false,
                    zero,
                    zero,
                    reason
            );
        }

        Map<UUID, PricingComponentResponse> altCompById = new LinkedHashMap<>();
        for (PricingComponentResponse c : alternativeVersion.components()) {
            altCompById.put(c.id(), c);
        }

        List<TaxableLineInput> taxableInputs = new ArrayList<>();
        for (PricingCalculationLineResponse line : simulatedTrace.lines()) {
            if (line.finalAmount() == null || line.finalAmount().compareTo(BigDecimal.ZERO) == 0) {
                continue;
            }
            PricingComponentResponse comp = altCompById.get(line.pricingComponentId());
            boolean taxable = comp == null || comp.taxable();
            InvoiceLineType lineType = comparisonCalculator.isRecurringLine(line.chargeType(), line.metricId())
                    ? InvoiceLineType.RECURRING_FEE
                    : InvoiceLineType.USAGE_CHARGE;
            taxableInputs.add(new TaxableLineInput(lineType, line.componentName(), taxable, line.finalAmount()));
        }
        if (simulatedTrace.commitmentTopUpAmount() != null
                && simulatedTrace.commitmentTopUpAmount().compareTo(BigDecimal.ZERO) > 0) {
            taxableInputs.add(new TaxableLineInput(
                    InvoiceLineType.OTHER_CONFIGURED_CHARGE,
                    "Plan Minimum Commitment Top-Up",
                    true,
                    simulatedTrace.commitmentTopUpAmount()
            ));
        }

        Instant taxReference = inv.issueDate() != null ? inv.issueDate() : baseline.periodEnd();
        TaxEstimateResponse simTaxEstimate = taxEstimationApi.estimateTax(orgId, taxReference, currency, taxableInputs);
        Money origTax = baseline.originalTaxAmount();
        Money simTax = Money.ofNonNegative(
                simTaxEstimate.estimatedTaxAmount() != null ? simTaxEstimate.estimatedTaxAmount() : BigDecimal.ZERO,
                currency
        );

        if (!simTaxEstimate.taxDetermined() && origTax.amount().compareTo(BigDecimal.ZERO) > 0) {
            return new TaxComparisonResult(
                    SimulationComparisonBasis.PRE_TAX_PRICING_ENGINE_EQUIVALENT,
                    false,
                    zero,
                    zero,
                    "Normalized to PRE_TAX_PRICING_ENGINE_EQUIVALENT: " + simTaxEstimate.determinationNote()
            );
        }

        if (origTax.amount().compareTo(BigDecimal.ZERO) == 0 && simTax.amount().compareTo(BigDecimal.ZERO) == 0) {
            return new TaxComparisonResult(
                    SimulationComparisonBasis.PRE_TAX_PRICING_ENGINE_EQUIVALENT,
                    false,
                    zero,
                    zero,
                    "Zero tax applicable for billing period; subtotal equals tax-inclusive total."
            );
        }

        return new TaxComparisonResult(
                SimulationComparisonBasis.TAX_INCLUSIVE_COMPARABLE,
                true,
                origTax,
                simTax,
                "Tax estimated read-only using TaxEstimationApi at reference timestamp " + taxReference + "."
        );
    }

    private LineComparisonBundle buildComparisonLines(
            UUID simulationId,
            UUID orgId,
            BaselineContext baseline,
            PricingPlanVersionResponse alternativeVersion,
            PricingCalculationTraceResponse simulatedTrace,
            AggregationResolution aggRes
    ) {
        CurrencyCode currency = baseline.currency();
        Map<UUID, PricingComponentResponse> origCompById = new LinkedHashMap<>();
        if (baseline.originalPlanVersion() != null) {
            for (PricingComponentResponse c : baseline.originalPlanVersion().components()) {
                origCompById.put(c.id(), c);
            }
        }
        Map<UUID, PricingComponentResponse> altCompById = new LinkedHashMap<>();
        for (PricingComponentResponse c : alternativeVersion.components()) {
            altCompById.put(c.id(), c);
        }

        Map<String, BucketAccumulator> buckets = new LinkedHashMap<>();

        // 1. Collect original baseline amounts by bucket key
        if (baseline.originalInvoiceTrace() != null) {
            Map<UUID, PricingCalculationLineResponse> origCalcByLineId = new LinkedHashMap<>();
            if (baseline.originalCalcTrace() != null) {
                for (PricingCalculationLineResponse cl : baseline.originalCalcTrace().lines()) {
                    origCalcByLineId.put(cl.id(), cl);
                }
            }
            for (InvoiceLineResponse invLine : baseline.originalInvoiceTrace().lines()) {
                if (invLine.lineType() == InvoiceLineType.PRORATION_ADJUSTMENT) {
                    continue;
                }
                String bucketKey = resolveBucketKey(invLine.metricId(), invLine.metricCode(), invLine.description(),
                        invLine.lineType() == InvoiceLineType.RECURRING_FEE);
                BucketAccumulator acc = buckets.computeIfAbsent(bucketKey, k -> new BucketAccumulator(
                        k, invLine.metricId(), invLine.metricCode()
                ));
                acc.originalAmount = acc.originalAmount.add(invLine.grossAmount());
                acc.originalComponentName = firstNonNull(acc.originalComponentName, invLine.description());
                PricingCalculationLineResponse calcLine = invLine.pricingCalculationLineId() != null
                        ? origCalcByLineId.get(invLine.pricingCalculationLineId())
                        : null;
                acc.originalCalcLine = firstNonNull(acc.originalCalcLine, calcLine);
                if (invLine.pricingComponentId() != null) {
                    PricingComponentResponse comp = origCompById.get(invLine.pricingComponentId());
                    acc.originalComponent = firstNonNull(acc.originalComponent, comp);
                }
                if (calcLine != null && acc.originalChargeType == null) {
                    acc.originalChargeType = calcLine.chargeType();
                } else if (acc.originalChargeType == null && acc.originalComponent != null) {
                    acc.originalChargeType = acc.originalComponent.chargeType();
                } else if (acc.originalChargeType == null && invLine.lineType() == InvoiceLineType.RECURRING_FEE) {
                    acc.originalChargeType = BuiltInChargeTypes.FLAT_FEE;
                }
                if (acc.usageAggregationId == null && invLine.usageAggregationId() != null) {
                    acc.usageAggregationId = invLine.usageAggregationId();
                }
                if (acc.originalRevision == null && invLine.usageAggregationRevision() != null) {
                    acc.originalRevision = invLine.usageAggregationRevision();
                }
                if (acc.aggregatedQuantity == null && invLine.quantity() != null) {
                    acc.aggregatedQuantity = invLine.quantity();
                }
            }
        } else if (baseline.originalCalcTrace() != null) {
            for (PricingCalculationLineResponse cl : baseline.originalCalcTrace().lines()) {
                String bucketKey = resolveBucketKey(cl.metricId(), cl.metricCode(), cl.componentName(),
                        comparisonCalculator.isRecurringLine(cl.chargeType(), cl.metricId()));
                BucketAccumulator acc = buckets.computeIfAbsent(bucketKey, k -> new BucketAccumulator(
                        k, cl.metricId(), cl.metricCode()
                ));
                acc.originalAmount = acc.originalAmount.add(cl.finalAmount());
                acc.originalComponentName = firstNonNull(acc.originalComponentName, cl.componentName());
                acc.originalChargeType = firstNonNull(acc.originalChargeType, cl.chargeType());
                acc.originalCalcLine = firstNonNull(acc.originalCalcLine, cl);
                acc.originalComponent = firstNonNull(acc.originalComponent, origCompById.get(cl.pricingComponentId()));
                acc.usageAggregationId = firstNonNull(acc.usageAggregationId, cl.aggregationId());
                acc.originalRevision = firstNonNull(acc.originalRevision, cl.aggregationRevision());
                acc.aggregatedQuantity = firstNonNull(acc.aggregatedQuantity, cl.originalQuantity());
            }
            if (baseline.originalCalcTrace().commitmentTopUpAmount() != null
                    && baseline.originalCalcTrace().commitmentTopUpAmount().compareTo(BigDecimal.ZERO) > 0) {
                BucketAccumulator acc = buckets.computeIfAbsent(BUCKET_PLAN_MIN_COMMITMENT,
                        k -> new BucketAccumulator(k, null, null));
                acc.originalAmount = acc.originalAmount.add(baseline.originalCalcTrace().commitmentTopUpAmount());
                acc.originalComponentName = "Plan Minimum Commitment Top-Up";
                acc.originalChargeType = "MINIMUM_COMMITMENT";
            }
        }

        // 2. Merge simulated pricing calculation lines into the same buckets
        for (PricingCalculationLineResponse sl : simulatedTrace.lines()) {
            String bucketKey = resolveBucketKey(sl.metricId(), sl.metricCode(), sl.componentName(),
                    comparisonCalculator.isRecurringLine(sl.chargeType(), sl.metricId()));
            BucketAccumulator acc = buckets.computeIfAbsent(bucketKey, k -> new BucketAccumulator(
                    k, sl.metricId(), sl.metricCode()
            ));
            acc.alternativeAmount = acc.alternativeAmount.add(sl.finalAmount());
            acc.alternativeComponentName = firstNonNull(acc.alternativeComponentName, sl.componentName());
            acc.alternativeChargeType = firstNonNull(acc.alternativeChargeType, sl.chargeType());
            acc.alternativeCalcLine = firstNonNull(acc.alternativeCalcLine, sl);
            acc.alternativeComponent = firstNonNull(acc.alternativeComponent, altCompById.get(sl.pricingComponentId()));

            if (sl.metricId() != null) {
                UsageAggregationResponse resolvedAgg = aggRes.aggregationsByMetric().get(sl.metricId());
                if (resolvedAgg != null) {
                    acc.usageAggregationId = resolvedAgg.id();
                    acc.simulatedRevision = resolvedAgg.resultRevision();
                    acc.aggregatedQuantity = resolvedAgg.aggregatedValue();
                } else {
                    acc.usageAggregationId = firstNonNull(acc.usageAggregationId, sl.aggregationId());
                    acc.simulatedRevision = firstNonNull(acc.simulatedRevision, sl.aggregationRevision());
                    acc.aggregatedQuantity = firstNonNull(acc.aggregatedQuantity, sl.originalQuantity());
                }
                acc.originalRevision = firstNonNull(acc.originalRevision, aggRes.originalRevisionsByMetric().get(sl.metricId()));
            }
        }

        if (simulatedTrace.commitmentTopUpAmount() != null
                && simulatedTrace.commitmentTopUpAmount().compareTo(BigDecimal.ZERO) > 0) {
            BucketAccumulator acc = buckets.computeIfAbsent(BUCKET_PLAN_MIN_COMMITMENT,
                    k -> new BucketAccumulator(k, null, null));
            acc.alternativeAmount = acc.alternativeAmount.add(simulatedTrace.commitmentTopUpAmount());
            acc.alternativeComponentName = "Plan Minimum Commitment Top-Up";
            acc.alternativeChargeType = "MINIMUM_COMMITMENT";
        }

        List<PricingSimulationLineEntity> lineEntities = new ArrayList<>();
        List<DriverSummary> drivers = new ArrayList<>();
        int lineNum = 1;
        for (BucketAccumulator acc : buckets.values()) {
            BigDecimal origAmt = Money.of(acc.originalAmount, currency).amount();
            BigDecimal altAmt = Money.of(acc.alternativeAmount, currency).amount();
            BigDecimal diffAmt = altAmt.subtract(origAmt);

            String metricCode = firstNonNull(acc.metricCode,
                    acc.metricId != null ? aggRes.metricCodesById().get(acc.metricId) : null);
            String metricName = acc.metricId != null ? aggRes.metricNamesById().get(acc.metricId) : null;
            String origRule = acc.originalComponent != null
                    ? ruleExplainer.describeComponentRule(acc.originalComponent)
                    : (acc.originalCalcLine != null ? ruleExplainer.describeLineRule(acc.originalCalcLine) : null);
            String altRule = acc.alternativeComponent != null
                    ? ruleExplainer.describeComponentRule(acc.alternativeComponent)
                    : (acc.alternativeCalcLine != null ? ruleExplainer.describeLineRule(acc.alternativeCalcLine) : null);

            boolean lineDrift = acc.originalRevision != null && acc.simulatedRevision != null
                    && !acc.originalRevision.equals(acc.simulatedRevision);

            String label = firstNonNull(metricName, firstNonNull(metricCode,
                    firstNonNull(acc.alternativeComponentName, firstNonNull(acc.originalComponentName, acc.bucketKey))));
            String reason = ruleExplainer.explainDifference(
                    label,
                    acc.originalComponent,
                    acc.alternativeComponent,
                    acc.originalCalcLine,
                    acc.alternativeCalcLine,
                    origAmt,
                    altAmt,
                    lineDrift
            );

            Map<String, Object> lineMeta = new LinkedHashMap<>();
            if (acc.originalCalcLine != null && acc.originalCalcLine.freeAllowanceQuantity() != null) {
                lineMeta.put("originalFreeAllowance", acc.originalCalcLine.freeAllowanceQuantity().toPlainString());
            }
            if (acc.alternativeCalcLine != null && acc.alternativeCalcLine.freeAllowanceQuantity() != null) {
                lineMeta.put("alternativeFreeAllowance", acc.alternativeCalcLine.freeAllowanceQuantity().toPlainString());
            }
            if (acc.alternativeCalcLine != null && acc.alternativeCalcLine.tierAllocations() != null
                    && !acc.alternativeCalcLine.tierAllocations().isEmpty()) {
                lineMeta.put("alternativeTierCount", acc.alternativeCalcLine.tierAllocations().size());
            }
            if (lineDrift) {
                lineMeta.put("revisionDriftDetected", true);
            }

            lineEntities.add(new PricingSimulationLineEntity(
                    UuidV7Generator.next(),
                    simulationId,
                    orgId,
                    lineNum++,
                    truncate(acc.bucketKey, 120),
                    acc.metricId,
                    truncate(metricCode, 100),
                    truncate(metricName, 150),
                    acc.usageAggregationId,
                    acc.originalRevision,
                    acc.simulatedRevision,
                    acc.aggregatedQuantity,
                    truncate(acc.originalComponentName, 150),
                    truncate(acc.originalChargeType, 40),
                    truncate(origRule, 500),
                    origAmt,
                    truncate(acc.alternativeComponentName, 150),
                    truncate(acc.alternativeChargeType, 40),
                    truncate(altRule, 500),
                    altAmt,
                    diffAmt,
                    currency,
                    truncate(reason, 500),
                    lineMeta
            ));

            drivers.add(new DriverSummary(acc.bucketKey, label, diffAmt, reason));
        }

        List<Map<String, Object>> topDrivers = drivers.stream()
                .sorted(Comparator.comparing((DriverSummary d) -> d.diff().abs()).reversed())
                .limit(5)
                .map(d -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("bucketKey", d.bucketKey());
                    m.put("label", d.label());
                    m.put("differenceAmount", d.diff().toPlainString());
                    m.put("reason", d.reason());
                    return m;
                })
                .toList();

        return new LineComparisonBundle(lineEntities, topDrivers);
    }

    private Map<String, Object> buildExplanationSummary(
            BaselineContext baseline,
            PricingPlanVersionResponse alternativeVersion,
            TaxComparisonResult taxComparison,
            AggregationResolution aggRes,
            List<Map<String, Object>> topDrivers
    ) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("originalPlanSummary", baseline.originalPlanVersion() != null
                ? ruleExplainer.describePlanSummary(baseline.originalPlanVersion())
                : (baseline.originalPlanVersionId() != null ? "Plan version " + baseline.originalPlanVersionId() : "Historical window baseline"));
        summary.put("alternativePlanSummary", ruleExplainer.describePlanSummary(alternativeVersion));
        summary.put("comparisonBasis", taxComparison.comparisonBasis().name());
        summary.put("taxComparable", taxComparison.taxComparable());
        summary.put("taxNote", taxComparison.note());
        if (baseline.buckets().excludedProrationAmount().amount().compareTo(BigDecimal.ZERO) != 0) {
            summary.put("excludedProrationAmount", baseline.buckets().excludedProrationAmount().amount().toPlainString());
            summary.put("excludedProrationNote",
                    "Mid-cycle proration adjustment excluded from comparable subtotal to match full-period alternative pricing.");
        }
        summary.put("revisionDriftDetected", aggRes.revisionDriftDetected());
        if (!aggRes.driftMetricCodes().isEmpty()) {
            Set<String> uniqueCodes = new LinkedHashSet<>(aggRes.driftMetricCodes());
            summary.put("revisionDriftMetrics", new ArrayList<>(uniqueCodes));
            summary.put("revisionDriftNote",
                    "One or more Phase 4 usage aggregations were revised after the original invoice was issued; candidate simulation used current persisted window values.");
        }
        summary.put("primaryDrivers", topDrivers);
        summary.put("readOnlyGuarantee",
                "Evaluated in dry-run mode against persisted Phase 4 aggregations; zero invoices, subscriptions, or usage records modified.");
        return summary;
    }

    private String resolveBucketKey(UUID metricId, String metricCode, String fallbackName, boolean recurring) {
        if (metricId != null) {
            return "METRIC:" + metricId;
        }
        if (metricCode != null && !metricCode.isBlank()) {
            return "METRIC_CODE:" + metricCode.trim().toUpperCase();
        }
        String label = fallbackName != null && !fallbackName.isBlank() ? fallbackName.trim().toUpperCase() : "UNNAMED";
        return (recurring ? "RECURRING:" : "CHARGE:") + label;
    }

    private void validateSelectorMatch(String fieldName, UUID requested, UUID expected) {
        if (requested != null && expected != null && !requested.equals(expected)) {
            throw new SimulationException(
                    SimulationErrorCode.INVALID_HISTORICAL_WINDOW,
                    "Requested " + fieldName + " '" + requested + "' does not match historical baseline '" + expected + "'."
            );
        }
    }

    private static <T> T firstNonNull(T first, T second) {
        return first != null ? first : second;
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) return null;
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }

    private record BaselineContext(
            UUID customerId,
            UUID subscriptionId,
            UUID subscriptionPeriodId,
            UUID originalInvoiceId,
            Instant periodStart,
            Instant periodEnd,
            WindowGranularity granularity,
            UUID originalPlanId,
            UUID originalPlanVersionId,
            PricingPlanVersionResponse originalPlanVersion,
            CurrencyCode currency,
            InvoiceTraceResponse originalInvoiceTrace,
            PricingCalculationTraceResponse originalCalcTrace,
            BucketBreakdown buckets,
            Money originalTaxAmount,
            BigDecimal originalInvoiceGrandTotal
    ) {
    }

    private record AggregationResolution(
            Map<UUID, UsageAggregationResponse> aggregationsByMetric,
            Map<UUID, UUID> aggregationIdsByMetricId,
            Map<UUID, Long> originalRevisionsByMetric,
            Map<UUID, String> metricNamesById,
            Map<UUID, String> metricCodesById,
            Map<String, Object> sourceAggregationRevisions,
            boolean revisionDriftDetected,
            List<String> driftMetricCodes
    ) {
    }

    private record TaxComparisonResult(
            SimulationComparisonBasis comparisonBasis,
            boolean taxComparable,
            Money originalComparableTax,
            Money simulatedTax,
            String note
    ) {
    }

    private record LineComparisonBundle(
            List<PricingSimulationLineEntity> entities,
            List<Map<String, Object>> topDrivers
    ) {
    }

    private record DriverSummary(String bucketKey, String label, BigDecimal diff, String reason) {
    }

    private static final class BucketAccumulator {
        final String bucketKey;
        final UUID metricId;
        final String metricCode;
        UUID usageAggregationId;
        Long originalRevision;
        Long simulatedRevision;
        BigDecimal aggregatedQuantity;
        String originalComponentName;
        String originalChargeType;
        PricingComponentResponse originalComponent;
        PricingCalculationLineResponse originalCalcLine;
        BigDecimal originalAmount = BigDecimal.ZERO;
        String alternativeComponentName;
        String alternativeChargeType;
        PricingComponentResponse alternativeComponent;
        PricingCalculationLineResponse alternativeCalcLine;
        BigDecimal alternativeAmount = BigDecimal.ZERO;

        BucketAccumulator(String bucketKey, UUID metricId, String metricCode) {
            this.bucketKey = bucketKey;
            this.metricId = metricId;
            this.metricCode = metricCode;
        }
    }
}
