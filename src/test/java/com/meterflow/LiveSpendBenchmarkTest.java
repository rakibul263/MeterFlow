package com.meterflow;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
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
import com.meterflow.invoicing.domain.TaxCalculator;
import com.meterflow.invoicing.infrastructure.persistence.TaxRuleEntity;
import com.meterflow.invoicing.infrastructure.persistence.TaxRuleJpaRepository;
import com.meterflow.livespend.api.BudgetPeriodType;
import com.meterflow.livespend.api.BudgetScope;
import com.meterflow.livespend.domain.BudgetThresholdCalculator;
import com.meterflow.livespend.domain.SpendCalculationAggregator;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.MetricResponse;
import com.meterflow.metering.api.MetricStatus;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.domain.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Reproducible in-JVM benchmark measuring live spend calculation throughput and latency
 * across pricing strategies, tax estimation, credit offsetting, and threshold evaluation.
 */
class LiveSpendBenchmarkTest {

    private static final Logger log = LoggerFactory.getLogger(LiveSpendBenchmarkTest.class);

    @Test
    void executesTwoThousandLiveSpendCalculationsWithMeasuredLatencyPercentiles() {
        var registry = new ChargeCalculatorRegistry(List.of(
                new FlatFeePricingStrategy(),
                new PerUnitPricingStrategy(),
                new GraduatedTierPricingStrategy(),
                new VolumeTierPricingStrategy(),
                new PackagePricingStrategy(),
                new PerSeatPricingStrategy()
        ));
        var engine = new PricingCalculationEngine(registry, new PricingConfigurationValidator(registry));
        var aggregator = new SpendCalculationAggregator();
        var thresholdCalculator = new BudgetThresholdCalculator();

        UUID orgId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID apiMetricId = UUID.randomUUID();
        UUID flatCompId = UUID.randomUUID();
        UUID apiCompId = UUID.randomUUID();
        Instant start = Instant.parse("2026-12-01T00:00:00Z");
        Instant end = Instant.parse("2027-01-01T00:00:00Z");
        Instant now = Instant.parse("2026-12-15T12:00:00Z");

        PricingPlanVersionModel model = new PricingPlanVersionModel(
                versionId, planId, orgId, "BENCH_PRO", "Bench Pro", 1,
                PricingPlanVersionStatus.PUBLISHED, BillingCycle.MONTHLY, CurrencyCode.BDT,
                start, start, null, null,
                List.of(
                        new PricingComponentModel(flatCompId, 1, "Base", null, BuiltInChargeTypes.FLAT_FEE,
                                null, null, true, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, new BigDecimal("1000.00"), null, null, null, null, null, false, null),
                                List.of(), null, null),
                        new PricingComponentModel(apiCompId, 2, "API Calls", null, BuiltInChargeTypes.GRADUATED_TIER,
                                apiMetricId, "API_CALLS", false, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, null, null, null, null, null, false, null),
                                List.of(new TierSpec(1, BigDecimal.ZERO, null, new BigDecimal("0.25"), BigDecimal.ZERO)),
                                null, null)
                )
        );
        PricingPlanVersionResponse planVerResp = new PricingPlanVersionResponse(
                versionId, planId, orgId, "BENCH_PRO", "Bench Pro", 1,
                PricingPlanVersionStatus.PUBLISHED, BillingCycle.MONTHLY, CurrencyCode.BDT,
                start, start, null, null,
                model.components().stream().map(c -> new PricingComponentResponse(
                        c.id(), c.sortOrder(), c.displayName(), c.description(), c.chargeType(),
                        c.metricId(), c.metricCode(), c.proratable(), c.taxable(), c.configuration(),
                        c.tiers(), c.freeAllowance(), c.minimumCommitment())).toList()
        );
        Map<UUID, MetricResponse> metricsMap = Map.of(
                apiMetricId, new MetricResponse(apiMetricId, orgId, "API_CALLS", "API_CALLS", "API Calls", null,
                        "calls", AggregationType.SUM, null, null, MetricStatus.ACTIVE, true, List.of(), Map.of(), 0L, now, now)
        );

        TaxRuleEntity vatRule = new TaxRuleEntity(
                UUID.randomUUID(), orgId, "VAT_15", "VAT 15%", null, TaxType.VAT,
                new BigDecimal("15.0000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.ALL,
                1, start, null, true, now, now
        );
        TaxRuleJpaRepository taxRepo = mock(TaxRuleJpaRepository.class);
        when(taxRepo.findActiveEffectiveAt(orgId, end)).thenReturn(List.of(vatRule));
        TaxEstimationService taxEstimationService = new TaxEstimationService(taxRepo, new TaxCalculator());

        PricingPeriod period = new PricingPeriod(WindowGranularity.MONTHLY, start, end);
        int iterations = 2000;
        long[] durationsNs = new long[iterations];

        long suiteStart = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            long t0 = System.nanoTime();
            UUID customerId = UUID.randomUUID();
            PricingPlanEvaluationResult eval = engine.calculate(
                    model,
                    customerId,
                    period,
                    Map.of(apiCompId, new ResolvedUsageInput(
                            apiMetricId, "API_CALLS", UUID.randomUUID(), 1L, AggregationType.SUM,
                            BigDecimal.valueOf(1000L + (i % 500)))),
                    false
            );
            PricingCalculationTraceResponse trace = new PricingCalculationTraceResponse(
                    UUID.randomUUID(), orgId, customerId, planId, versionId, "BENCH_PRO", "Bench Pro", 1,
                    CurrencyCode.BDT, WindowGranularity.MONTHLY, start, end,
                    eval.subtotalBeforeCommitment().amount(), eval.planMinimumCommitmentAmount(),
                    eval.commitmentTopUpAmount().amount(), eval.preRoundingTotal(),
                    eval.finalTotalAmount().amount(), eval.roundingMode(), now, eval.traceSummary(),
                    eval.lines().stream().map(h -> new PricingCalculationLineResponse(
                            UUID.randomUUID(), h.outcome().componentId(), h.sortOrder(), h.outcome().componentName(),
                            h.outcome().chargeType(), h.outcome().metricId(), h.outcome().metricCode(),
                            h.outcome().aggregationId(), h.outcome().aggregationRevision(), h.outcome().originalQuantity(),
                            h.outcome().freeAllowanceQuantity(), h.outcome().consumedAllowanceQuantity(),
                            h.outcome().billableQuantity(), h.outcome().appliedUnitPrice(), h.outcome().packageSize(),
                            h.outcome().packageRoundingPolicy(), h.outcome().packagesCharged(), h.outcome().tierAllocations(),
                            h.outcome().minimumCommitmentAmount(), h.outcome().commitmentTopUpAmount(),
                            h.outcome().preRoundingAmount(), h.outcome().finalAmount().amount(),
                            CurrencyCode.BDT, h.outcome().roundingMode(), h.outcome().extraDetails())).toList()
            );
            var preTax = aggregator.assemblePreTaxAndTaxInputs(planVerResp, trace, List.of(), metricsMap);
            TaxEstimateResponse taxResp = taxEstimationService.estimateTax(orgId, end, CurrencyCode.BDT, preTax.taxableLines());
            var finalAmounts = aggregator.finalizeAmounts(CurrencyCode.BDT, preTax, taxResp, new BigDecimal("100.00"));
            BigDecimal pct = thresholdCalculator.computeConsumptionPercentage(
                    finalAmounts.preTaxSubtotalAmount(), new BigDecimal("1500.00"));
            assertThat(finalAmounts.estimatedAmountDue()).isPositive();
            assertThat(pct).isNotNull();
            durationsNs[i] = System.nanoTime() - t0;
        }
        long elapsedMs = (System.nanoTime() - suiteStart) / 1_000_000L;
        Arrays.sort(durationsNs);
        double p50Us = durationsNs[(int) (iterations * 0.50)] / 1000.0;
        double p95Us = durationsNs[(int) (iterations * 0.95)] / 1000.0;
        double p99Us = durationsNs[(int) (iterations * 0.99)] / 1000.0;

        log.info("LiveSpendBenchmarkTest iterations={} elapsedMs={} p50Us={} p95Us={} p99Us={}",
                iterations, elapsedMs, p50Us, p95Us, p99Us);
        assertThat(p99Us).isLessThan(50_000.0);
    }
}
