package com.meterflow.livespend.application;

import com.meterflow.catalogue.api.CalculatePricingRequest;
import com.meterflow.catalogue.api.PlanCatalogueQueryApi;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingEngineApi;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.credits.api.CreditAccountResponse;
import com.meterflow.credits.api.CreditAccountStatus;
import com.meterflow.credits.api.CreditQueryApi;
import com.meterflow.invoicing.api.TaxEstimateResponse;
import com.meterflow.invoicing.api.TaxEstimationApi;
import com.meterflow.livespend.api.BudgetConsumptionSummaryResponse;
import com.meterflow.livespend.api.EstimateFreshnessStatus;
import com.meterflow.livespend.api.LiveSpendEstimateResponse;
import com.meterflow.livespend.domain.LiveSpendErrorCode;
import com.meterflow.livespend.domain.LiveSpendException;
import com.meterflow.livespend.domain.SpendCalculationAggregator;
import com.meterflow.livespend.domain.SpendFreshnessEvaluator;
import com.meterflow.livespend.infrastructure.persistence.JdbcSpendEstimateUpsertHelper;
import com.meterflow.livespend.infrastructure.persistence.SpendEstimateEntity;
import com.meterflow.livespend.infrastructure.persistence.SpendEstimateJpaRepository;
import com.meterflow.metering.api.AggregationWindow;
import com.meterflow.metering.api.MetricCatalogueApi;
import com.meterflow.metering.api.MetricResponse;
import com.meterflow.metering.api.UsageAggregationQueryApi;
import com.meterflow.metering.api.UsageAggregationResponse;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.domain.Money;
import com.meterflow.subscription.api.ProrationAdjustmentResponse;
import com.meterflow.subscription.api.SubscriptionPeriodResponse;
import com.meterflow.subscription.api.SubscriptionQueryApi;
import com.meterflow.subscription.api.SubscriptionResponse;
import com.meterflow.subscription.api.SubscriptionStatus;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Transactional executor recalculating live spend estimates using existing Phase 4-8 modules,
 * persisting authoritative PostgreSQL snapshots, evaluating budget threshold alerts, and warming Redis.
 */
@Service
public class LiveSpendCalculationExecutor {

    public static final String ESTIMATE_DISCLAIMER =
            "Estimate only: accrued current-period charges are not a finalized invoice or payment obligation. "
                    + "Final totals may change as additional events arrive, within 72-hour late-event grace windows, "
                    + "or when taxes, credits, prorations, and adjustments are finalized.";

    private static final Set<SubscriptionStatus> ACTIVE_STATUSES = Set.of(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.TRIALING,
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.PAUSED
    );

    private final SubscriptionQueryApi subscriptionQueryApi;
    private final PlanCatalogueQueryApi planCatalogueQueryApi;
    private final PricingEngineApi pricingEngineApi;
    private final UsageAggregationQueryApi aggregationQueryApi;
    private final MetricCatalogueApi metricCatalogueApi;
    private final TaxEstimationApi taxEstimationApi;
    private final CreditQueryApi creditQueryApi;
    private final SpendEstimateJpaRepository estimateRepository;
    private final JdbcSpendEstimateUpsertHelper upsertHelper;
    private final SpendCalculationAggregator aggregator;
    private final SpendFreshnessEvaluator freshnessEvaluator;
    private final BudgetThresholdEvaluationService thresholdEvaluationService;
    private final LiveSpendCacheService cacheService;
    private final MeterFlowLiveSpendProperties properties;
    private final ClockProvider clockProvider;
    private final LiveSpendMetrics metrics;

    public LiveSpendCalculationExecutor(
            SubscriptionQueryApi subscriptionQueryApi,
            PlanCatalogueQueryApi planCatalogueQueryApi,
            PricingEngineApi pricingEngineApi,
            UsageAggregationQueryApi aggregationQueryApi,
            MetricCatalogueApi metricCatalogueApi,
            TaxEstimationApi taxEstimationApi,
            CreditQueryApi creditQueryApi,
            SpendEstimateJpaRepository estimateRepository,
            JdbcSpendEstimateUpsertHelper upsertHelper,
            SpendCalculationAggregator aggregator,
            SpendFreshnessEvaluator freshnessEvaluator,
            BudgetThresholdEvaluationService thresholdEvaluationService,
            LiveSpendCacheService cacheService,
            MeterFlowLiveSpendProperties properties,
            ClockProvider clockProvider,
            LiveSpendMetrics metrics
    ) {
        this.subscriptionQueryApi = subscriptionQueryApi;
        this.planCatalogueQueryApi = planCatalogueQueryApi;
        this.pricingEngineApi = pricingEngineApi;
        this.aggregationQueryApi = aggregationQueryApi;
        this.metricCatalogueApi = metricCatalogueApi;
        this.taxEstimationApi = taxEstimationApi;
        this.creditQueryApi = creditQueryApi;
        this.estimateRepository = estimateRepository;
        this.upsertHelper = upsertHelper;
        this.aggregator = aggregator;
        this.freshnessEvaluator = freshnessEvaluator;
        this.thresholdEvaluationService = thresholdEvaluationService;
        this.cacheService = cacheService;
        this.properties = properties;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
    }

    @Transactional
    public LiveSpendEstimateResponse getOrComputeFromPostgres(
            SubscriptionResponse sub,
            SubscriptionPeriodResponse period,
            boolean forceRecalculate
    ) {
        Instant now = clockProvider.now();
        Optional<SpendEstimateEntity> existingOpt = estimateRepository
                .findByOrganizationIdAndSubscriptionIdAndSubscriptionPeriodId(
                        sub.organizationId(), sub.id(), period.id());

        if (!forceRecalculate && existingOpt.isPresent()) {
            SpendEstimateEntity existing = existingOpt.get();
            if (!existing.isNeedsRefresh()
                    && freshnessEvaluator.isFresh(false, existing.getLastCalculatedAt(), now, properties.maxStaleAge())) {
                List<SpendEstimateEntity> customerActiveEstimates = resolveCustomerActiveEstimates(
                        sub.organizationId(), sub.customerId(), existing);
                List<BudgetConsumptionSummaryResponse> budgets = thresholdEvaluationService.evaluateAndBuildSummaries(
                        sub.organizationId(), sub.customerId(), sub.id(), customerActiveEstimates, true);
                LiveSpendEstimateResponse response = buildResponse(
                        existing, sub.status(), budgets, now, false, "POSTGRESQL_SNAPSHOT");
                cacheService.putAfterCommit(response);
                return response;
            }
        }

        return computeAndPersist(sub, period);
    }

    @Transactional
    public LiveSpendEstimateResponse computeAndPersist(
            SubscriptionResponse sub,
            SubscriptionPeriodResponse period
    ) {
        Timer.Sample sample = metrics.startSample();
        try {
            UUID orgId = sub.organizationId();
            UUID customerId = sub.customerId();
            Instant now = clockProvider.now();

            PricingPlanVersionResponse planVersion = planCatalogueQueryApi
                    .findPlanVersion(orgId, period.pricingPlanVersionId())
                    .orElseThrow(() -> new LiveSpendException(
                            LiveSpendErrorCode.ESTIMATE_NOT_AVAILABLE,
                            "Pinned pricing plan version not found for subscription."
                    ));

            Instant effectiveEnd = resolveEffectivePeriodEnd(sub, period);
            PricingResolution resolution = resolveUsageAndCalculateDryRun(orgId, customerId, planVersion, period.periodStart(), effectiveEnd);

            List<ProrationAdjustmentResponse> prorations = subscriptionQueryApi.findProrationAdjustmentsInWindow(
                    orgId, sub.id(), period.periodStart(), effectiveEnd);

            SpendCalculationAggregator.PreTaxAssembly preTax = aggregator.assemblePreTaxAndTaxInputs(
                    planVersion, resolution.pricingTrace(), prorations, resolution.metricsById());

            TaxEstimateResponse taxEstimate = taxEstimationApi.estimateTax(
                    orgId, effectiveEnd, sub.currency(), preTax.taxableLines());

            BigDecimal eligibleCredits = resolveEligibleCreditBalance(orgId, customerId, sub);
            SpendCalculationAggregator.FinalEstimateAmounts totals = aggregator.finalizeAmounts(
                    sub.currency(), preTax, taxEstimate, eligibleCredits);

            upsertHelper.ensureRowExists(
                    UuidV7Generator.next(),
                    orgId,
                    customerId,
                    sub.id(),
                    period.id(),
                    sub.pricingPlanId(),
                    planVersion.id(),
                    planVersion.planCode(),
                    planVersion.planName(),
                    planVersion.versionNumber(),
                    sub.currency(),
                    period.periodStart(),
                    effectiveEnd,
                    ESTIMATE_DISCLAIMER,
                    now
            );

            SpendEstimateEntity entity = estimateRepository
                    .findByOrganizationIdAndSubscriptionIdAndSubscriptionPeriodId(orgId, sub.id(), period.id())
                    .orElseThrow();

            entity.updateSnapshot(
                    sub.pricingPlanId(),
                    planVersion.id(),
                    planVersion.planCode(),
                    planVersion.planName(),
                    planVersion.versionNumber(),
                    sub.currency(),
                    period.periodStart(),
                    effectiveEnd,
                    preTax.recurringCharges(),
                    preTax.usageCharges(),
                    preTax.packageCharges(),
                    preTax.commitmentImpact(),
                    preTax.prorationAmount(),
                    totals.preTaxSubtotalAmount(),
                    taxEstimate.taxDetermined(),
                    totals.estimatedTaxAmount(),
                    taxEstimate.determinationNote(),
                    totals.totalBeforeCreditsAmount(),
                    totals.eligibleCreditBalance(),
                    totals.estimatedCreditOffset(),
                    totals.estimatedAmountDue(),
                    preTax.metricBreakdown(),
                    taxEstimate.taxLines(),
                    ESTIMATE_DISCLAIMER,
                    now
            );
            estimateRepository.saveAndFlush(entity);
            metrics.recordCalculation();

            List<SpendEstimateEntity> activeCustomerEstimates = resolveCustomerActiveEstimates(orgId, customerId, entity);
            List<BudgetConsumptionSummaryResponse> budgets = thresholdEvaluationService.evaluateAndBuildSummaries(
                    orgId, customerId, sub.id(), activeCustomerEstimates, true);

            LiveSpendEstimateResponse response = buildResponse(
                    entity, sub.status(), budgets, now, false, "POSTGRESQL");
            cacheService.putAfterCommit(response);
            return response;
        } finally {
            metrics.stopCalculationTimer(sample);
        }
    }

    @Transactional
    public void markDirtyAndEvict(UUID organizationId, UUID customerId, UUID subscriptionId) {
        Instant now = clockProvider.now();
        estimateRepository.markDirtyForScope(organizationId, customerId, subscriptionId, now);

        List<SubscriptionResponse> affected = subscriptionQueryApi.findCustomerSubscriptions(organizationId, customerId);
        for (SubscriptionResponse sub : affected) {
            if (subscriptionId != null && !subscriptionId.equals(sub.id())) {
                continue;
            }
            subscriptionQueryApi.findOpenPeriod(organizationId, sub.id())
                    .ifPresent(open -> cacheService.evictAfterCommit(
                            organizationId, sub.customerId(), sub.id(), open.id()));
        }
    }

    @Transactional
    public boolean refreshSingleByEstimateId(UUID estimateId) {
        Optional<SpendEstimateEntity> lockedOpt = estimateRepository.claimByIdForUpdate(estimateId);
        if (lockedOpt.isEmpty()) {
            return false;
        }
        SpendEstimateEntity entity = lockedOpt.get();
        Optional<SubscriptionResponse> subOpt = subscriptionQueryApi.findSubscription(
                entity.getOrganizationId(), entity.getSubscriptionId());
        if (subOpt.isEmpty() || !ACTIVE_STATUSES.contains(subOpt.get().status())) {
            entity.updateSnapshot(
                    entity.getPricingPlanId(),
                    entity.getPricingPlanVersionId(),
                    entity.getPlanCode(),
                    entity.getPlanName(),
                    entity.getVersionNumber(),
                    entity.getCurrency(),
                    entity.getBillingPeriodStart(),
                    entity.getBillingPeriodEnd(),
                    entity.getEstimatedRecurringCharges(),
                    entity.getEstimatedUsageCharges(),
                    entity.getEstimatedPackageCharges(),
                    entity.getEstimatedCommitmentImpact(),
                    entity.getEstimatedProrationAmount(),
                    entity.getEstimatedPreTaxAmount(),
                    entity.isTaxDetermined(),
                    entity.getEstimatedTaxAmount(),
                    entity.getTaxDeterminationNote(),
                    entity.getEstimatedTotalBeforeCredits(),
                    entity.getEligibleCreditBalance(),
                    entity.getEstimatedCreditOffset(),
                    entity.getEstimatedAmountDue(),
                    entity.getMetricBreakdown(),
                    entity.getTaxBreakdown(),
                    entity.getEstimateNotice(),
                    clockProvider.now()
            );
            estimateRepository.save(entity);
            return false;
        }

        SubscriptionResponse sub = subOpt.get();
        Optional<SubscriptionPeriodResponse> periodOpt = subscriptionQueryApi.findPeriod(
                sub.organizationId(), entity.getSubscriptionPeriodId());
        if (periodOpt.isEmpty()) {
            return false;
        }
        try {
            computeAndPersist(sub, periodOpt.get());
            return true;
        } catch (RuntimeException ex) {
            entity.recordRefreshFailure(ex.getMessage(), clockProvider.now());
            estimateRepository.save(entity);
            metrics.recordRefreshFailure();
            return false;
        }
    }

    private List<SpendEstimateEntity> resolveCustomerActiveEstimates(
            UUID organizationId,
            UUID customerId,
            SpendEstimateEntity currentFocus
    ) {
        Map<UUID, SubscriptionResponse> activeSubs = subscriptionQueryApi.findCustomerSubscriptions(organizationId, customerId)
                .stream()
                .filter(s -> ACTIVE_STATUSES.contains(s.status()))
                .collect(Collectors.toMap(SubscriptionResponse::id, s -> s, (a, b) -> a, LinkedHashMap::new));

        Map<UUID, SpendEstimateEntity> bySubId = new LinkedHashMap<>();
        for (SpendEstimateEntity e : estimateRepository
                .findByOrganizationIdAndCustomerIdOrderByBillingPeriodStartDescLastCalculatedAtDesc(organizationId, customerId)) {
            SubscriptionResponse activeSub = activeSubs.get(e.getSubscriptionId());
            if (activeSub != null && !bySubId.containsKey(e.getSubscriptionId())) {
                bySubId.put(e.getSubscriptionId(), e);
            }
        }
        if (currentFocus != null) {
            bySubId.put(currentFocus.getSubscriptionId(), currentFocus);
        }
        return List.copyOf(bySubId.values());
    }

    private PricingResolution resolveUsageAndCalculateDryRun(
            UUID orgId,
            UUID customerId,
            PricingPlanVersionResponse planVersion,
            Instant windowStart,
            Instant windowEnd
    ) {
        List<PricingComponentResponse> metricComponents = planVersion.components().stream()
                .filter(c -> c.metricId() != null || (c.metricCode() != null && !c.metricCode().isBlank()))
                .toList();

        Map<UUID, MetricResponse> metricsById = new HashMap<>();
        Map<UUID, UUID> metricIdsByComp = new LinkedHashMap<>();
        for (PricingComponentResponse c : metricComponents) {
            MetricResponse metric = resolveMetric(orgId, c);
            metricsById.put(metric.id(), metric);
            metricIdsByComp.put(c.id(), metric.id());
        }

        AggregationWindow alignedMonthly = AggregationWindow.monthly(windowStart);
        boolean isMonthlyPeriod = alignedMonthly.windowStart().equals(windowStart)
                && alignedMonthly.windowEnd().equals(windowEnd);
        boolean allMonthlyAllowances = planVersion.components().stream()
                .allMatch(c -> c.freeAllowance() == null || c.freeAllowance().windowGranularity() == WindowGranularity.MONTHLY);

        Map<UUID, UUID> componentAggIds = new HashMap<>();
        WindowGranularity selectedGranularity = WindowGranularity.CUSTOM;

        if (isMonthlyPeriod && allMonthlyAllowances && !metricComponents.isEmpty()) {
            selectedGranularity = WindowGranularity.MONTHLY;
            for (PricingComponentResponse c : metricComponents) {
                UUID metricId = metricIdsByComp.get(c.id());
                UsageAggregationResponse agg = aggregationQueryApi
                        .findAggregation(orgId, customerId, metricId, WindowGranularity.MONTHLY, windowStart, windowEnd)
                        .orElseGet(() -> aggregationQueryApi.recomputeWindow(orgId, customerId, metricId, alignedMonthly));
                componentAggIds.put(c.id(), agg.id());
            }
        } else if (!metricComponents.isEmpty()) {
            AggregationWindow customWindow = AggregationWindow.custom(windowStart, windowEnd);
            for (PricingComponentResponse c : metricComponents) {
                UUID metricId = metricIdsByComp.get(c.id());
                UsageAggregationResponse agg = aggregationQueryApi.recomputeWindow(
                        orgId, customerId, metricId, customWindow);
                componentAggIds.put(c.id(), agg.id());
            }
        }

        CalculatePricingRequest request = new CalculatePricingRequest(
                customerId,
                planVersion.id(),
                selectedGranularity,
                windowStart,
                windowEnd,
                planVersion.currency(),
                null,
                componentAggIds
        );

        PricingCalculationTraceResponse trace = pricingEngineApi.evaluateDryRun(orgId, request, false);
        return new PricingResolution(trace, metricsById);
    }

    private MetricResponse resolveMetric(UUID orgId, PricingComponentResponse c) {
        if (c.metricId() != null) {
            return metricCatalogueApi.findByOrganizationAndId(orgId, c.metricId())
                    .orElseThrow(() -> new LiveSpendException(
                            LiveSpendErrorCode.METRIC_NOT_FOUND,
                            "Referenced billable metric not found in organization."
                    ));
        }
        return metricCatalogueApi.findActiveByOrganizationAndCode(orgId, c.metricCode())
                .orElseThrow(() -> new LiveSpendException(
                        LiveSpendErrorCode.METRIC_NOT_FOUND,
                        "Referenced billable metric '" + c.metricCode() + "' not found in organization."
                ));
    }

    private BigDecimal resolveEligibleCreditBalance(UUID orgId, UUID customerId, SubscriptionResponse sub) {
        Money sum = Money.zero(sub.currency());
        for (CreditAccountResponse acct : creditQueryApi.findCustomerCreditAccounts(orgId, customerId)) {
            if (acct.currency() == sub.currency() && acct.status() == CreditAccountStatus.ACTIVE) {
                sum = sum.add(Money.of(acct.availableBalanceAmount(), sub.currency()));
            }
        }
        return sum.amount();
    }

    private Instant resolveEffectivePeriodEnd(SubscriptionResponse sub, SubscriptionPeriodResponse period) {
        if (sub.cancelledAt() != null && sub.cancelledAt().isBefore(period.periodEnd()) && sub.cancelledAt().isAfter(period.periodStart())) {
            return sub.cancelledAt();
        }
        return period.periodEnd();
    }

    private LiveSpendEstimateResponse buildResponse(
            SpendEstimateEntity entity,
            SubscriptionStatus subscriptionStatus,
            List<BudgetConsumptionSummaryResponse> budgets,
            Instant now,
            boolean cacheHit,
            String cacheSource
    ) {
        EstimateFreshnessStatus freshness = freshnessEvaluator.status(
                entity.isNeedsRefresh(), entity.getLastCalculatedAt(), now, properties.maxStaleAge());

        BudgetConsumptionSummaryResponse primaryBudget = selectPrimaryBudget(entity.getSubscriptionId(), budgets);

        return new LiveSpendEstimateResponse(
                true,
                entity.getEstimateNotice(),
                entity.getOrganizationId(),
                entity.getCustomerId(),
                entity.getSubscriptionId(),
                entity.getSubscriptionPeriodId(),
                subscriptionStatus,
                entity.getBillingPeriodStart(),
                entity.getBillingPeriodEnd(),
                entity.getCurrency(),
                entity.getPricingPlanId(),
                entity.getPricingPlanVersionId(),
                entity.getPlanCode(),
                entity.getPlanName(),
                entity.getVersionNumber(),
                entity.getEstimatedRecurringCharges(),
                entity.getEstimatedUsageCharges(),
                entity.getEstimatedPackageCharges(),
                entity.getEstimatedCommitmentImpact(),
                entity.getEstimatedProrationAmount(),
                entity.getEstimatedPreTaxAmount(),
                entity.isTaxDetermined(),
                entity.getEstimatedTaxAmount(),
                entity.getTaxDeterminationNote(),
                entity.getTaxBreakdown(),
                entity.getEstimatedTotalBeforeCredits(),
                entity.getEligibleCreditBalance(),
                entity.getEstimatedCreditOffset(),
                entity.getEstimatedAmountDue(),
                primaryBudget != null ? primaryBudget.budgetLimit() : null,
                primaryBudget != null ? primaryBudget.budgetConsumed() : null,
                primaryBudget != null ? primaryBudget.remainingBudget() : null,
                primaryBudget != null ? primaryBudget.consumptionPercentage() : null,
                budgets,
                entity.getMetricBreakdown(),
                entity.getLastCalculatedAt(),
                freshness == EstimateFreshnessStatus.FRESH,
                cacheHit,
                freshness,
                cacheSource
        );
    }

    private BudgetConsumptionSummaryResponse selectPrimaryBudget(
            UUID subscriptionId,
            List<BudgetConsumptionSummaryResponse> budgets
    ) {
        if (budgets == null || budgets.isEmpty()) {
            return null;
        }
        return budgets.stream()
                .filter(b -> subscriptionId.equals(b.subscriptionId()) && b.metricId() == null)
                .findFirst()
                .or(() -> budgets.stream().filter(b -> b.subscriptionId() == null && b.metricId() == null).findFirst())
                .orElse(budgets.get(0));
    }

    private record PricingResolution(
            PricingCalculationTraceResponse pricingTrace,
            Map<UUID, MetricResponse> metricsById
    ) {
    }
}
