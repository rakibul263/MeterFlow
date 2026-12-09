package com.meterflow;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.FreeAllowanceSpec;
import com.meterflow.catalogue.api.MinimumCommitmentScope;
import com.meterflow.catalogue.api.MinimumCommitmentSpec;
import com.meterflow.catalogue.api.PackageRoundingPolicy;
import com.meterflow.catalogue.api.PricingCalculationLineResponse;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingPeriod;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.catalogue.api.ResolvedUsageInput;
import com.meterflow.catalogue.api.TierSpec;
import com.meterflow.catalogue.domain.ChargeCalculatorRegistry;
import com.meterflow.catalogue.domain.FlatFeePricingStrategy;
import com.meterflow.catalogue.domain.GraduatedTierPricingStrategy;
import com.meterflow.catalogue.domain.PackagePricingStrategy;
import com.meterflow.catalogue.domain.PerSeatPricingStrategy;
import com.meterflow.catalogue.domain.PerUnitPricingStrategy;
import com.meterflow.catalogue.domain.PricingCalculationEngine;
import com.meterflow.catalogue.domain.PricingComponentModel;
import com.meterflow.catalogue.domain.PricingConfigurationValidator;
import com.meterflow.catalogue.domain.PricingPlanEvaluationResult;
import com.meterflow.catalogue.domain.PricingPlanVersionModel;
import com.meterflow.catalogue.domain.VolumeTierPricingStrategy;
import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxCategoryScope;
import com.meterflow.invoicing.api.TaxEstimateResponse;
import com.meterflow.invoicing.api.TaxType;
import com.meterflow.invoicing.application.TaxEstimationService;
import com.meterflow.invoicing.domain.InvoiceDraft;
import com.meterflow.invoicing.domain.InvoiceDraftCalculator;
import com.meterflow.invoicing.domain.TaxCalculator;
import com.meterflow.invoicing.domain.TaxRuleSpec;
import com.meterflow.invoicing.domain.InvoiceTraceVisitor;
import com.meterflow.invoicing.infrastructure.persistence.TaxRuleEntity;
import com.meterflow.invoicing.infrastructure.persistence.TaxRuleJpaRepository;
import com.meterflow.livespend.api.AlertDeliveryStatus;
import com.meterflow.livespend.api.BudgetConsumptionSummaryResponse;
import com.meterflow.livespend.api.BudgetPeriodType;
import com.meterflow.livespend.api.BudgetScope;
import com.meterflow.livespend.api.BudgetThresholdReachedEvent;
import com.meterflow.livespend.api.EstimateFreshnessStatus;
import com.meterflow.livespend.api.LiveSpendEstimateResponse;
import com.meterflow.livespend.domain.BudgetThresholdCalculator;
import com.meterflow.livespend.domain.SpendCalculationAggregator;
import com.meterflow.livespend.domain.SpendFreshnessEvaluator;
import com.meterflow.livespend.application.BudgetThresholdEvaluationService;
import com.meterflow.livespend.application.LiveSpendCacheService;
import com.meterflow.livespend.application.LiveSpendMetrics;
import com.meterflow.livespend.application.LiveSpendRefreshRateLimiter;
import com.meterflow.livespend.application.MeterFlowLiveSpendProperties;
import com.meterflow.livespend.infrastructure.persistence.BudgetThresholdAlertEntity;
import com.meterflow.livespend.infrastructure.persistence.BudgetThresholdAlertJpaRepository;
import com.meterflow.livespend.infrastructure.persistence.CustomerBudgetEntity;
import com.meterflow.livespend.infrastructure.persistence.CustomerBudgetJpaRepository;
import com.meterflow.livespend.infrastructure.persistence.JdbcBudgetAlertStore;
import com.meterflow.livespend.infrastructure.persistence.SpendEstimateEntity;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.MetricResponse;
import com.meterflow.metering.api.MetricStatus;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.notification.application.BudgetThresholdNotificationListener;
import com.meterflow.notification.application.NotificationOrganizationContextResolver;
import com.meterflow.notification.application.NotificationService;
import com.meterflow.notification.infrastructure.persistence.JdbcNotificationInsertHelper;
import com.meterflow.notification.infrastructure.persistence.NotificationJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.OutboxCommand;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.exception.RateLimitExceededException;
import com.meterflow.subscription.api.BillableSubscriptionPeriod;
import com.meterflow.subscription.api.ProrationAdjustmentResponse;
import com.meterflow.subscription.api.SubscriptionPeriodStatus;
import com.meterflow.subscription.api.SubscriptionStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Service-layer verification covering Redis cache hit/staleness/outage fallback,
 * rate limiting, durable multi-threshold ascending alert deduplication + outbox + notification listener,
 * and empirical QA5 independent accuracy reconciliation against Phase 5 & Phase 7 engines.
 */
class LiveSpendServicesAndQa5ReconciliationTest {

    private static final Logger log = LoggerFactory.getLogger(LiveSpendServicesAndQa5ReconciliationTest.class);

    @Test
    @SuppressWarnings("unchecked")
    void verifiesRedisCacheHitStalenessOutageFallbackAndRateLimitProtection() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        LiveSpendMetrics metrics = new LiveSpendMetrics(meterRegistry);
        MeterFlowLiveSpendProperties props = new MeterFlowLiveSpendProperties(
                true, Duration.ofSeconds(60), Duration.ofSeconds(60),
                true, 5000L, 50, true, true, 2, Duration.ofSeconds(60), Duration.ofDays(30)
        );

        Instant now = Instant.parse("2026-12-09T12:00:00Z");
        ClockProvider clock = () -> now;

        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        ObjectProvider<StringRedisTemplate> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(redis);

        ObjectMapper mapper = new ObjectMapper();
        LiveSpendCacheService cacheService = new LiveSpendCacheService(
                props, redisProvider, mapper, new SpendFreshnessEvaluator(), clock, metrics);

        UUID orgId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID subId = UUID.randomUUID();
        UUID periodId = UUID.randomUUID();
        String cacheKey = LiveSpendCacheService.cacheKey(orgId, custId, subId, periodId);

        LiveSpendEstimateResponse freshPayload = new LiveSpendEstimateResponse(
                true, "Estimate only", orgId, custId, subId, periodId, SubscriptionStatus.ACTIVE,
                now.minusSeconds(3600), now.plusSeconds(86400), CurrencyCode.BDT,
                UUID.randomUUID(), UUID.randomUUID(), "PRO", "Pro", 1,
                new BigDecimal("500.00"), new BigDecimal("250.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("750.00"), true, new BigDecimal("112.50"),
                "VAT", List.of(), new BigDecimal("862.50"),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("862.50"),
                null, null, null, null, List.of(), List.of(),
                now.minusSeconds(15), true, false, EstimateFreshnessStatus.FRESH, "POSTGRESQL"
        );
        when(valueOps.get(cacheKey)).thenReturn(mapper.writeValueAsString(freshPayload));

        Optional<LiveSpendEstimateResponse> hit = cacheService.getFresh(orgId, custId, subId, periodId);
        assertThat(hit).isPresent();
        assertThat(hit.get().cacheHit()).isTrue();
        assertThat(hit.get().cacheSource()).isEqualTo("REDIS");
        assertThat(meterRegistry.counter("meterflow.spend.cache.hit").count()).isEqualTo(1.0);

        // Stale entry (> 60s old) is bypassed and deleted
        LiveSpendEstimateResponse stalePayload = new LiveSpendEstimateResponse(
                true, "Estimate only", orgId, custId, subId, periodId, SubscriptionStatus.ACTIVE,
                now.minusSeconds(3600), now.plusSeconds(86400), CurrencyCode.BDT,
                freshPayload.pricingPlanId(), freshPayload.pricingPlanVersionId(), "PRO", "Pro", 1,
                new BigDecimal("500.00"), new BigDecimal("250.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("750.00"), true, new BigDecimal("112.50"),
                "VAT", List.of(), new BigDecimal("862.50"),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("862.50"),
                null, null, null, null, List.of(), List.of(),
                now.minusSeconds(90), true, false, EstimateFreshnessStatus.FRESH, "POSTGRESQL"
        );
        when(valueOps.get(cacheKey)).thenReturn(mapper.writeValueAsString(stalePayload));
        assertThat(cacheService.getFresh(orgId, custId, subId, periodId)).isEmpty();
        assertThat(meterRegistry.counter("meterflow.spend.cache.stale").count()).isEqualTo(1.0);
        verify(redis, times(1)).delete(cacheKey);

        // Redis outage gracefully degrades to empty cache (triggers PostgreSQL fallback cleanly)
        when(valueOps.get(cacheKey)).thenThrow(new RedisConnectionFailureException("Redis connection refused"));
        assertThat(cacheService.getFresh(orgId, custId, subId, periodId)).isEmpty();
        assertThat(meterRegistry.counter("meterflow.spend.cache.miss").count()).isEqualTo(1.0);

        // Rate limiter degrades gracefully to JVM fallback when Redis fails and still enforces 429 limit
        when(redisProvider.getIfAvailable()).thenReturn(null);
        LiveSpendRefreshRateLimiter limiter = new LiveSpendRefreshRateLimiter(props, redisProvider, clock);
        UUID actorId = UUID.randomUUID();
        limiter.checkAllowed(orgId, actorId);
        limiter.checkAllowed(orgId, actorId);
        assertThatThrownBy(() -> limiter.checkAllowed(orgId, actorId))
                .isInstanceOf(RateLimitExceededException.class)
                .satisfies(ex -> assertThat(((RateLimitExceededException) ex).getRetryAfterSeconds()).isEqualTo(60L));
    }

    @Test
    void verifiesMultiThresholdAscendingPublicationOutboxDedupAndNotificationPersistence() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        LiveSpendMetrics metrics = new LiveSpendMetrics(meterRegistry);
        Instant now = Instant.parse("2026-12-09T12:00:00Z");
        ClockProvider clock = () -> now;

        CustomerBudgetJpaRepository budgetRepo = mock(CustomerBudgetJpaRepository.class);
        BudgetThresholdAlertJpaRepository alertRepo = mock(BudgetThresholdAlertJpaRepository.class);
        JdbcBudgetAlertStore alertStore = mock(JdbcBudgetAlertStore.class);
        OutboxWriter outboxWriter = mock(OutboxWriter.class);
        List<BudgetThresholdReachedEvent> publishedEvents = new ArrayList<>();
        ApplicationEventPublisher publisher = evt -> {
            if (evt instanceof BudgetThresholdReachedEvent e) {
                publishedEvents.add(e);
            }
        };

        BudgetThresholdEvaluationService evalService = new BudgetThresholdEvaluationService(
                budgetRepo, alertRepo, alertStore, new BudgetThresholdCalculator(),
                outboxWriter, publisher, clock, metrics);

        UUID orgId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID subId = UUID.randomUUID();
        UUID periodId = UUID.randomUUID();
        UUID budgetId = UUID.randomUUID();

        CustomerBudgetEntity budget = new CustomerBudgetEntity(
                budgetId, orgId, custId, subId, null, BudgetScope.SUBSCRIPTION,
                "Monthly API Guard", new BigDecimal("1000.00"), CurrencyCode.BDT,
                BudgetPeriodType.BILLING_PERIOD, List.of(50, 80, 100), null, now
        );
        SpendEstimateEntity estimate = new SpendEstimateEntity(
                UUID.randomUUID(), orgId, custId, subId, periodId, UUID.randomUUID(), UUID.randomUUID(),
                "PRO", "Pro", 1, CurrencyCode.BDT, now.minusSeconds(3600), now.plusSeconds(86400),
                "Estimate only", now
        );
        estimate.updateSnapshot(
                estimate.getPricingPlanId(), estimate.getPricingPlanVersionId(), "PRO", "Pro", 1,
                CurrencyCode.BDT, estimate.getBillingPeriodStart(), estimate.getBillingPeriodEnd(),
                new BigDecimal("500.00"), new BigDecimal("550.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("1050.00"), true, new BigDecimal("157.50"),
                "VAT", new BigDecimal("1207.50"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("1207.50"),
                List.of(), List.of(), "Estimate only", now
        );

        when(budgetRepo.findByOrganizationIdAndCustomerIdAndActiveTrueOrderByCreatedAtAscIdAsc(orgId, custId))
                .thenReturn(List.of(budget));
        when(alertRepo.findByBudgetIdAndBillingPeriodKeyOrderByThresholdPercentAsc(budgetId, "SUB:" + periodId))
                .thenReturn(List.of());
        // First evaluation wins insert for 50, 80, 100
        when(alertStore.tryInsertAlert(any(), any(), any(), eq(budgetId), any(), any(), eq("SUB:" + periodId),
                any(), any(), any(Integer.class), any(), any(), any(), any(), eq(AlertDeliveryStatus.PUBLISHED), any(), any()))
                .thenAnswer(inv -> Optional.of(inv.getArgument(0, UUID.class)));

        List<BudgetConsumptionSummaryResponse> summaries = evalService.evaluateAndBuildSummaries(
                orgId, custId, subId, List.of(estimate), true);

        assertThat(summaries).hasSize(1);
        assertThat(summaries.get(0).consumptionPercentage()).isEqualByComparingTo("105.0000");
        assertThat(summaries.get(0).remainingBudget()).isEqualByComparingTo("0.00");
        assertThat(publishedEvents).extracting(BudgetThresholdReachedEvent::thresholdPercent)
                .containsExactly(50, 80, 100);
        verify(outboxWriter, times(3)).enqueue(any(OutboxCommand.class));

        // Concurrent duplicate race loses ON CONFLICT insert -> emits 0 duplicate events
        publishedEvents.clear();
        when(alertStore.tryInsertAlert(any(), any(), any(), eq(budgetId), any(), any(), eq("SUB:" + periodId),
                any(), any(), any(Integer.class), any(), any(), any(), any(), eq(AlertDeliveryStatus.PUBLISHED), any(), any()))
                .thenReturn(Optional.empty());
        evalService.evaluateAndBuildSummaries(orgId, custId, subId, List.of(estimate), true);
        assertThat(publishedEvents).isEmpty();

        // Notification listener delegates to idempotent JdbcNotificationInsertHelper
        JdbcNotificationInsertHelper notifHelper = mock(JdbcNotificationInsertHelper.class);
        when(notifHelper.tryInsertInAppNotification(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Optional.of(UUID.randomUUID()));
        NotificationService notifService = new NotificationService(
                mock(NotificationJpaRepository.class), notifHelper,
                mock(NotificationOrganizationContextResolver.class), clock);
        BudgetThresholdNotificationListener listener = new BudgetThresholdNotificationListener(notifService);
        BudgetThresholdReachedEvent sampleEvt = new BudgetThresholdReachedEvent(
                UUID.randomUUID(), orgId, custId, budgetId, "Monthly API Guard", BudgetScope.SUBSCRIPTION,
                subId, null, "SUB:" + periodId, now.minusSeconds(3600), now.plusSeconds(86400),
                80, new BigDecimal("850.00"), new BigDecimal("1000.00"), new BigDecimal("85.0000"),
                CurrencyCode.BDT, now, UUID.randomUUID()
        );
        listener.onBudgetThresholdReached(sampleEvt);

        ArgumentCaptor<String> titleCaptor = ArgumentCaptor.forClass(String.class);
        verify(notifHelper).tryInsertInAppNotification(
                any(), eq(orgId), eq(custId), eq(sampleEvt.alertId()),
                eq("BUDGET_THRESHOLD_REACHED"), titleCaptor.capture(), any(), any(), eq(now));
        assertThat(titleCaptor.getValue()).contains("80%");
    }

    @Test
    void reconcilesLiveSpendEstimateAgainstPhase7InvoiceAcrossExclusiveAndInclusiveTaxQa5() {
        var registry = new ChargeCalculatorRegistry(List.of(
                new FlatFeePricingStrategy(),
                new PerUnitPricingStrategy(),
                new GraduatedTierPricingStrategy(),
                new VolumeTierPricingStrategy(),
                new PackagePricingStrategy(),
                new PerSeatPricingStrategy()
        ));
        PricingCalculationEngine pricingEngine = new PricingCalculationEngine(
                registry, new PricingConfigurationValidator(registry));
        TaxCalculator taxCalculator = new TaxCalculator();
        InvoiceDraftCalculator invoiceDraftCalculator = new InvoiceDraftCalculator(
                taxCalculator, new InvoiceTraceVisitor());
        SpendCalculationAggregator liveAggregator = new SpendCalculationAggregator();

        UUID orgId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID subId = UUID.randomUUID();
        UUID periodId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        Instant periodStart = Instant.parse("2026-12-01T00:00:00Z");
        Instant periodEnd = Instant.parse("2027-01-01T00:00:00Z");
        Instant now = Instant.parse("2026-12-15T12:00:00Z");

        UUID flatCompId = UUID.randomUUID();
        UUID tierCompId = UUID.randomUUID();
        UUID pkgCompId = UUID.randomUUID();
        UUID seatCompId = UUID.randomUUID();

        UUID apiMetricId = UUID.randomUUID();
        UUID smsMetricId = UUID.randomUUID();
        UUID seatMetricId = UUID.randomUUID();

        List<TierSpec> tiers = List.of(
                new TierSpec(1, BigDecimal.ZERO, new BigDecimal("1000"), new BigDecimal("0.50"), BigDecimal.ZERO),
                new TierSpec(2, new BigDecimal("1000"), null, new BigDecimal("0.30"), BigDecimal.ZERO)
        );

        PricingPlanVersionModel versionModel = new PricingPlanVersionModel(
                versionId, planId, orgId, "ENT_BDT", "Enterprise Plan", 1,
                PricingPlanVersionStatus.PUBLISHED, BillingCycle.MONTHLY, CurrencyCode.BDT,
                periodStart, periodStart, null,
                new MinimumCommitmentSpec(MinimumCommitmentScope.PLAN_LEVEL, new BigDecimal("2500.00"), CurrencyCode.BDT),
                List.of(
                        new PricingComponentModel(flatCompId, 1, "Platform Base", null, BuiltInChargeTypes.FLAT_FEE,
                                null, null, true, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, new BigDecimal("1000.00"), null, null, null, null, null, false, null),
                                List.of(), null, null),
                        new PricingComponentModel(tierCompId, 2, "API Calls", null, BuiltInChargeTypes.GRADUATED_TIER,
                                apiMetricId, "API_CALLS", false, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, null, null, null, null, null, false, null),
                                tiers, new FreeAllowanceSpec(new BigDecimal("200"), WindowGranularity.MONTHLY, false), null),
                        new PricingComponentModel(pkgCompId, 3, "SMS Packs", null, BuiltInChargeTypes.PACKAGE,
                                smsMetricId, "SMS_SENT", false, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, null, new BigDecimal("100"), new BigDecimal("40.00"), PackageRoundingPolicy.CEILING, null, false, null),
                                List.of(), null, null),
                        new PricingComponentModel(seatCompId, 4, "Seats", null, BuiltInChargeTypes.PER_SEAT,
                                seatMetricId, "SEATS", true, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, null, null, null, null, new BigDecimal("150.00"), true, null),
                                List.of(), null, null)
                )
        );

        Map<UUID, ResolvedUsageInput> usageMap = Map.of(
                tierCompId, new ResolvedUsageInput(apiMetricId, "API_CALLS", UUID.randomUUID(), 5L, AggregationType.SUM, new BigDecimal("1500")),
                pkgCompId, new ResolvedUsageInput(smsMetricId, "SMS_SENT", UUID.randomUUID(), 2L, AggregationType.SUM, new BigDecimal("235")),
                seatCompId, new ResolvedUsageInput(seatMetricId, "SEATS", UUID.randomUUID(), 3L, AggregationType.MAXIMUM, new BigDecimal("4"))
        );

        PricingPeriod pricingPeriod = new PricingPeriod(WindowGranularity.MONTHLY, periodStart, periodEnd);
        PricingPlanEvaluationResult evalResult = pricingEngine.calculate(versionModel, customerId, pricingPeriod, usageMap, false);

        List<PricingCalculationLineResponse> lineResponses = evalResult.lines().stream()
                .map(h -> new PricingCalculationLineResponse(
                        UUID.randomUUID(), h.outcome().componentId(), h.sortOrder(), h.outcome().componentName(),
                        h.outcome().chargeType(), h.outcome().metricId(), h.outcome().metricCode(),
                        h.outcome().aggregationId(), h.outcome().aggregationRevision(), h.outcome().originalQuantity(),
                        h.outcome().freeAllowanceQuantity(), h.outcome().consumedAllowanceQuantity(),
                        h.outcome().billableQuantity(), h.outcome().appliedUnitPrice(), h.outcome().packageSize(),
                        h.outcome().packageRoundingPolicy(), h.outcome().packagesCharged(), h.outcome().tierAllocations(),
                        h.outcome().minimumCommitmentAmount(), h.outcome().commitmentTopUpAmount(),
                        h.outcome().preRoundingAmount(), h.outcome().finalAmount().amount(),
                        evalResult.currency(), h.outcome().roundingMode(), h.outcome().extraDetails()
                ))
                .toList();

        PricingCalculationTraceResponse pricingTrace = new PricingCalculationTraceResponse(
                UUID.randomUUID(), orgId, customerId, planId, versionId, "ENT_BDT", "Enterprise Plan", 1,
                CurrencyCode.BDT, WindowGranularity.MONTHLY, periodStart, periodEnd,
                evalResult.subtotalBeforeCommitment().amount(), evalResult.planMinimumCommitmentAmount(),
                evalResult.commitmentTopUpAmount().amount(), evalResult.preRoundingTotal(),
                evalResult.finalTotalAmount().amount(), evalResult.roundingMode(), now,
                evalResult.traceSummary(), lineResponses
        );

        List<PricingComponentResponse> componentResponses = versionModel.components().stream()
                .map(c -> new PricingComponentResponse(
                        c.id(), c.sortOrder(), c.displayName(), c.description(), c.chargeType(),
                        c.metricId(), c.metricCode(), c.proratable(), c.taxable(), c.configuration(),
                        c.tiers(), c.freeAllowance(), c.minimumCommitment()
                ))
                .toList();
        PricingPlanVersionResponse planVersionResponse = new PricingPlanVersionResponse(
                versionId, planId, orgId, "ENT_BDT", "Enterprise Plan", 1,
                PricingPlanVersionStatus.PUBLISHED, BillingCycle.MONTHLY, CurrencyCode.BDT,
                periodStart, periodStart, null, versionModel.planMinimumCommitment(), componentResponses
        );

        List<ProrationAdjustmentResponse> prorations = List.of(
                new ProrationAdjustmentResponse(
                        UUID.randomUUID(), orgId, subId, UUID.randomUUID(), versionId, versionId,
                        CurrencyCode.BDT, new BigDecimal("500.00"), new BigDecimal("1000.00"),
                        periodStart, periodEnd, periodStart.plusSeconds(864000),
                        1814400L, 2678400L, new BigDecimal("0.677419"),
                        new BigDecimal("200.00"), new BigDecimal("500.00"), new BigDecimal("300.00"),
                        "HALF_EVEN", now, Map.of()
                )
        );

        Map<UUID, MetricResponse> metricsById = Map.of(
                apiMetricId, new MetricResponse(apiMetricId, orgId, "API_CALLS", "API_CALLS", "API Calls", null,
                        "calls", AggregationType.SUM, null, null, MetricStatus.ACTIVE, true, List.of(), Map.of(), 0L, now, now),
                smsMetricId, new MetricResponse(smsMetricId, orgId, "SMS_SENT", "SMS_SENT", "SMS Sent", null,
                        "messages", AggregationType.SUM, null, null, MetricStatus.ACTIVE, true, List.of(), Map.of(), 0L, now, now),
                seatMetricId, new MetricResponse(seatMetricId, orgId, "SEATS", "SEATS", "Seats", null,
                        "seats", AggregationType.MAXIMUM, null, null, MetricStatus.ACTIVE, true, List.of(), Map.of(), 0L, now, now)
        );

        BillableSubscriptionPeriod billablePeriod = new BillableSubscriptionPeriod(
                periodId, orgId, customerId, subId, planId, versionId,
                CurrencyCode.BDT, BillingCycle.MONTHLY, SubscriptionStatus.ACTIVE,
                SubscriptionPeriodStatus.OPEN, 4, true, 1, periodStart, periodEnd,
                periodEnd.plusSeconds(259200), null, null, null
        );

        // Scenario 1: EXCLUSIVE 15% VAT
        assertQa5ParityForTaxMode(
                orgId, periodStart, periodEnd, now, CurrencyCode.BDT, TaxCalculationMode.EXCLUSIVE,
                planVersionResponse, pricingTrace, prorations, metricsById, billablePeriod,
                taxCalculator, invoiceDraftCalculator, liveAggregator
        );

        // Scenario 2: INCLUSIVE 15% VAT
        assertQa5ParityForTaxMode(
                orgId, periodStart, periodEnd, now, CurrencyCode.BDT, TaxCalculationMode.INCLUSIVE,
                planVersionResponse, pricingTrace, prorations, metricsById, billablePeriod,
                taxCalculator, invoiceDraftCalculator, liveAggregator
        );
    }

    private void assertQa5ParityForTaxMode(
            UUID orgId,
            Instant periodStart,
            Instant periodEnd,
            Instant now,
            CurrencyCode currency,
            TaxCalculationMode mode,
            PricingPlanVersionResponse planVersionResponse,
            PricingCalculationTraceResponse pricingTrace,
            List<ProrationAdjustmentResponse> prorations,
            Map<UUID, MetricResponse> metricsById,
            BillableSubscriptionPeriod billablePeriod,
            TaxCalculator taxCalculator,
            InvoiceDraftCalculator invoiceDraftCalculator,
            SpendCalculationAggregator liveAggregator
    ) {
        TaxRuleEntity ruleEntity = new TaxRuleEntity(
                UUID.randomUUID(), orgId, "BD_VAT_" + mode.name(), "Bangladesh VAT",
                null, TaxType.VAT, new BigDecimal("15.0000"), mode,
                TaxCategoryScope.ALL, 1, periodStart, null, true, now, now
        );
        TaxRuleSpec ruleSpec = new TaxRuleSpec(
                ruleEntity.getId(), orgId, ruleEntity.getCode(), ruleEntity.getName(),
                ruleEntity.getTaxType(), ruleEntity.getRatePercent(), ruleEntity.getCalculationMode(),
                ruleEntity.getAppliesToCategory(), ruleEntity.getPriorityOrder(),
                ruleEntity.getEffectiveFrom(), ruleEntity.getEffectiveTo(), ruleEntity.isActive()
        );

        TaxRuleJpaRepository taxRepo = mock(TaxRuleJpaRepository.class);
        when(taxRepo.findActiveEffectiveAt(orgId, periodEnd)).thenReturn(List.of(ruleEntity));
        TaxEstimationService taxEstimationService = new TaxEstimationService(taxRepo, taxCalculator);

        SpendCalculationAggregator.PreTaxAssembly preTax = liveAggregator.assemblePreTaxAndTaxInputs(
                planVersionResponse, pricingTrace, prorations, metricsById);
        TaxEstimateResponse liveTax = taxEstimationService.estimateTax(orgId, periodEnd, currency, preTax.taxableLines());
        SpendCalculationAggregator.FinalEstimateAmounts liveFinal = liveAggregator.finalizeAmounts(
                currency, preTax, liveTax, BigDecimal.ZERO);

        InvoiceDraft invoiceDraft = invoiceDraftCalculator.calculateDraft(
                UUID.randomUUID(), UUID.randomUUID(), billablePeriod, planVersionResponse,
                pricingTrace, prorations, List.of(ruleSpec), now);

        BigDecimal liveComparableTotal = liveFinal.totalBeforeCreditsAmount();
        BigDecimal invoiceGrandTotal = invoiceDraft.getTotals().grandTotal().amount();
        BigDecimal absDiff = liveComparableTotal.subtract(invoiceGrandTotal).abs();
        BigDecimal deviationPct = invoiceGrandTotal.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO
                : absDiff.multiply(BigDecimal.valueOf(100)).divide(invoiceGrandTotal, 4, RoundingMode.HALF_EVEN);

        log.info("QA5_RECONCILIATION mode={} liveSubtotal={} liveTax={} liveTotal={} invoiceGrandTotal={} absDiff={} deviationPct={}",
                mode, liveFinal.preTaxSubtotalAmount(), liveFinal.estimatedTaxAmount(),
                liveComparableTotal, invoiceGrandTotal, absDiff, deviationPct);

        assertThat(liveFinal.preTaxSubtotalAmount()).isEqualByComparingTo(invoiceDraft.getTotals().subtotal().amount());
        assertThat(liveFinal.estimatedTaxAmount()).isEqualByComparingTo(invoiceDraft.getTotals().taxTotal().amount());
        assertThat(liveComparableTotal).isEqualByComparingTo(invoiceGrandTotal);
        assertThat(deviationPct).isLessThanOrEqualTo(new BigDecimal("1.0000"));
        assertThat(deviationPct).isEqualByComparingTo("0.0000");
    }
}
