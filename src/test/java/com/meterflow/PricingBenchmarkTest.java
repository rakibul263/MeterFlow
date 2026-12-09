package com.meterflow;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.FreeAllowanceSpec;
import com.meterflow.catalogue.api.MinimumCommitmentScope;
import com.meterflow.catalogue.api.MinimumCommitmentSpec;
import com.meterflow.catalogue.api.PackageRoundingPolicy;
import com.meterflow.catalogue.api.PricingPeriod;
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
import com.meterflow.metering.api.AggregationType;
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

/**
 * Reproducible JVM benchmark evaluating the multi-component pricing calculation pipeline
 * across 10,000 synthetic customer billing snapshots (all 6 strategies + allowance + minimum commitment).
 */
class PricingBenchmarkTest {

    private static final Logger log = LoggerFactory.getLogger(PricingBenchmarkTest.class);

    @Test
    void executesTenThousandMultiComponentCalculationsDeterministicallyWithMeasuredMetrics() {
        var registry = new ChargeCalculatorRegistry(List.of(
                new FlatFeePricingStrategy(),
                new PerUnitPricingStrategy(),
                new GraduatedTierPricingStrategy(),
                new VolumeTierPricingStrategy(),
                new PackagePricingStrategy(),
                new PerSeatPricingStrategy()
        ));
        var validator = new PricingConfigurationValidator(registry);
        var engine = new PricingCalculationEngine(registry, validator);

        UUID orgId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID apiCompId = UUID.randomUUID();
        UUID tokenCompId = UUID.randomUUID();
        UUID smsCompId = UUID.randomUUID();
        UUID seatCompId = UUID.randomUUID();
        UUID storageCompId = UUID.randomUUID();
        UUID apiMetricId = UUID.randomUUID();
        UUID tokenMetricId = UUID.randomUUID();
        UUID smsMetricId = UUID.randomUUID();
        UUID seatMetricId = UUID.randomUUID();
        UUID storageMetricId = UUID.randomUUID();

        PricingPlanVersionModel planVersion = new PricingPlanVersionModel(
                versionId, planId, orgId, "ENTERPRISE_BDT", "Enterprise SaaS Plan", 1,
                PricingPlanVersionStatus.PUBLISHED, BillingCycle.MONTHLY, CurrencyCode.BDT,
                null, Instant.now(), null,
                new MinimumCommitmentSpec(MinimumCommitmentScope.PLAN_LEVEL, new BigDecimal("2500.00"), CurrencyCode.BDT),
                List.of(
                        new PricingComponentModel(
                                UUID.randomUUID(), 1, "Platform Base", null, BuiltInChargeTypes.FLAT_FEE,
                                null, null, true, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, new BigDecimal("500.00"), null, null, null, null, null, true, Map.of()),
                                List.of(), null, null),
                        new PricingComponentModel(
                                apiCompId, 2, "API Calls", null, BuiltInChargeTypes.GRADUATED_TIER,
                                apiMetricId, "API_REQUESTS", false, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, null, null, null, null, null, true, Map.of()),
                                List.of(
                                        new TierSpec(1, new BigDecimal("0"), new BigDecimal("1000"), new BigDecimal("0.50"), BigDecimal.ZERO),
                                        new TierSpec(2, new BigDecimal("1000"), new BigDecimal("5000"), new BigDecimal("0.30"), BigDecimal.ZERO),
                                        new TierSpec(3, new BigDecimal("5000"), null, new BigDecimal("0.20"), BigDecimal.ZERO)),
                                new FreeAllowanceSpec(new BigDecimal("1000"), WindowGranularity.MONTHLY, false), null),
                        new PricingComponentModel(
                                tokenCompId, 3, "AI Tokens", null, BuiltInChargeTypes.VOLUME_TIER,
                                tokenMetricId, "AI_TOKENS", false, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, null, null, null, null, null, true, Map.of()),
                                List.of(
                                        new TierSpec(1, new BigDecimal("0"), new BigDecimal("5000"), new BigDecimal("0.10"), BigDecimal.ZERO),
                                        new TierSpec(2, new BigDecimal("5000"), null, new BigDecimal("0.05"), BigDecimal.ZERO)),
                                null, null),
                        new PricingComponentModel(
                                smsCompId, 4, "SMS Bundles", null, BuiltInChargeTypes.PACKAGE,
                                smsMetricId, "SMS_SENT", false, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, null, new BigDecimal("1000"), new BigDecimal("100.00"), PackageRoundingPolicy.CEILING, null, true, Map.of()),
                                List.of(), null, null),
                        new PricingComponentModel(
                                seatCompId, 5, "Seats", null, BuiltInChargeTypes.PER_SEAT,
                                seatMetricId, "ACTIVE_SEATS", true, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, null, null, null, null, new BigDecimal("250.00"), true, Map.of()),
                                List.of(), null, null),
                        new PricingComponentModel(
                                storageCompId, 6, "Storage GB", null, BuiltInChargeTypes.PER_UNIT,
                                storageMetricId, "STORAGE_GB", false, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, new BigDecimal("12.50"), null, null, null, null, true, Map.of()),
                                List.of(), null, null)
                )
        );

        PricingPeriod period = new PricingPeriod(
                WindowGranularity.MONTHLY,
                Instant.parse("2026-12-01T00:00:00Z"),
                Instant.parse("2027-01-01T00:00:00Z")
        );

        // Warm-up JIT (1,000 runs)
        for (int i = 0; i < 1000; i++) {
            engine.calculate(planVersion, orgId, period, Map.of(
                    apiCompId, new ResolvedUsageInput(apiMetricId, "API_REQUESTS", orgId, 1L, AggregationType.SUM, new BigDecimal("3500")),
                    tokenCompId, new ResolvedUsageInput(tokenMetricId, "AI_TOKENS", orgId, 1L, AggregationType.SUM, new BigDecimal("6000")),
                    smsCompId, new ResolvedUsageInput(smsMetricId, "SMS_SENT", orgId, 1L, AggregationType.SUM, new BigDecimal("2500")),
                    seatCompId, new ResolvedUsageInput(seatMetricId, "ACTIVE_SEATS", orgId, 1L, AggregationType.LATEST_VALUE, new BigDecimal("8")),
                    storageCompId, new ResolvedUsageInput(storageMetricId, "STORAGE_GB", orgId, 1L, AggregationType.MAXIMUM, new BigDecimal("24.5"))
            ), false);
        }

        int iterations = 10_000;
        long[] latenciesNs = new long[iterations];
        Runtime runtime = Runtime.getRuntime();
        long heapBefore = runtime.totalMemory() - runtime.freeMemory();
        long totalStart = System.nanoTime();
        BigDecimal checksum = BigDecimal.ZERO;

        for (int i = 0; i < iterations; i++) {
            long qtyOffset = i % 500;
            Map<UUID, ResolvedUsageInput> inputs = Map.of(
                    apiCompId, new ResolvedUsageInput(apiMetricId, "API_REQUESTS", orgId, 1L, AggregationType.SUM, BigDecimal.valueOf(2000 + qtyOffset * 10)),
                    tokenCompId, new ResolvedUsageInput(tokenMetricId, "AI_TOKENS", orgId, 1L, AggregationType.SUM, BigDecimal.valueOf(1000 + qtyOffset * 20)),
                    smsCompId, new ResolvedUsageInput(smsMetricId, "SMS_SENT", orgId, 1L, AggregationType.SUM, BigDecimal.valueOf(500 + qtyOffset * 5)),
                    seatCompId, new ResolvedUsageInput(seatMetricId, "ACTIVE_SEATS", orgId, 1L, AggregationType.LATEST_VALUE, BigDecimal.valueOf(5 + (i % 20))),
                    storageCompId, new ResolvedUsageInput(storageMetricId, "STORAGE_GB", orgId, 1L, AggregationType.MAXIMUM, new BigDecimal("10.25").add(BigDecimal.valueOf(i % 40)))
            );
            long t0 = System.nanoTime();
            PricingPlanEvaluationResult result = engine.calculate(planVersion, orgId, period, inputs, false);
            latenciesNs[i] = System.nanoTime() - t0;
            checksum = checksum.add(result.finalTotalAmount().amount());
        }

        long totalElapsedNs = System.nanoTime() - totalStart;
        long heapAfter = runtime.totalMemory() - runtime.freeMemory();
        Arrays.sort(latenciesNs);

        double totalSec = totalElapsedNs / 1_000_000_000.0;
        double throughput = iterations / totalSec;
        double avgMicros = (totalElapsedNs / (double) iterations) / 1_000.0;
        double p95Micros = latenciesNs[(int) (iterations * 0.95) - 1] / 1_000.0;
        double p99Micros = latenciesNs[(int) (iterations * 0.99) - 1] / 1_000.0;
        long heapDeltaMb = (heapAfter - heapBefore) / (1024 * 1024);

        log.info("PRICING_ENGINE_BENCHMARK iterations={} elapsedSec={} throughputCalcPerSec={} avgMicros={} p95Micros={} p99Micros={} heapDeltaMb={} checksum={}",
                iterations, String.format("%.4f", totalSec), String.format("%.1f", throughput),
                String.format("%.2f", avgMicros), String.format("%.2f", p95Micros),
                String.format("%.2f", p99Micros), heapDeltaMb, checksum.toPlainString());

        assertThat(checksum).isPositive();
        assertThat(throughput).isGreaterThan(1000.0);
    }
}
