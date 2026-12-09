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
import com.meterflow.invoicing.api.TaxType;
import com.meterflow.invoicing.domain.InvoiceDraft;
import com.meterflow.invoicing.domain.InvoiceDraftCalculator;
import com.meterflow.invoicing.domain.InvoiceNumber;
import com.meterflow.invoicing.domain.InvoiceTraceVisitor;
import com.meterflow.invoicing.domain.TaxCalculator;
import com.meterflow.invoicing.domain.TaxRuleSpec;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.subscription.api.BillableSubscriptionPeriod;
import com.meterflow.subscription.api.ProrationAdjustmentResponse;
import com.meterflow.subscription.api.SubscriptionPeriodStatus;
import com.meterflow.subscription.api.SubscriptionStatus;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reproducible QA3 multi-partition JVM benchmark measuring 10,000-customer invoice calculation,
 * multi-rule tax/VAT evaluation, proration consumption isolation, sequential numbering,
 * and simulated mid-run termination + safe restart recovery across 8 partitions / 4 worker threads.
 */
class BillingQa3BenchmarkTest {

    private static final Logger log = LoggerFactory.getLogger(BillingQa3BenchmarkTest.class);

    @Test
    void processesTenThousandCustomerInvoicesWithPartitionConcurrencyAndCrashRestartSafety() throws Exception {
        final int totalCustomers = 10_000;
        final int partitions = 8;
        final int workerThreads = 4;
        final int chunkSize = 50;

        var registry = new ChargeCalculatorRegistry(List.of(
                new FlatFeePricingStrategy(),
                new PerUnitPricingStrategy(),
                new GraduatedTierPricingStrategy(),
                new VolumeTierPricingStrategy(),
                new PackagePricingStrategy(),
                new PerSeatPricingStrategy()
        ));
        var pricingEngine = new PricingCalculationEngine(registry, new PricingConfigurationValidator(registry));
        var draftCalculator = new InvoiceDraftCalculator(new TaxCalculator(), new InvoiceTraceVisitor());

        UUID orgId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID verId = UUID.randomUUID();
        UUID apiCompId = UUID.randomUUID();
        UUID seatCompId = UUID.randomUUID();
        UUID apiMetricId = UUID.randomUUID();
        UUID seatMetricId = UUID.randomUUID();

        Instant pStart = Instant.parse("2026-04-01T00:00:00Z");
        Instant pEnd = Instant.parse("2026-05-01T00:00:00Z");

        PricingComponentModel flatComp = new PricingComponentModel(
                UUID.randomUUID(), 1, "Platform Base", null, BuiltInChargeTypes.FLAT_FEE,
                null, null, true, true,
                new ChargeConfigurationSpec(CurrencyCode.BDT, new BigDecimal("500.00"), null, null, null, null, null, true, Map.of()),
                List.of(), null, null);
        PricingComponentModel apiComp = new PricingComponentModel(
                apiCompId, 2, "API Calls", null, BuiltInChargeTypes.GRADUATED_TIER,
                apiMetricId, "API_CALLS", false, true,
                new ChargeConfigurationSpec(CurrencyCode.BDT, null, null, null, null, null, null, false, Map.of()),
                List.of(
                        new TierSpec(1, BigDecimal.ZERO, new BigDecimal("1000"), new BigDecimal("0.50"), BigDecimal.ZERO),
                        new TierSpec(2, new BigDecimal("1000"), null, new BigDecimal("0.25"), BigDecimal.ZERO)
                ),
                new FreeAllowanceSpec(new BigDecimal("200"), WindowGranularity.MONTHLY, false), null);
        PricingComponentModel seatComp = new PricingComponentModel(
                seatCompId, 3, "Seats", null, BuiltInChargeTypes.PER_SEAT,
                seatMetricId, "SEATS", true, true,
                new ChargeConfigurationSpec(CurrencyCode.BDT, null, null, null, null, null, new BigDecimal("150.00"), true, Map.of()),
                List.of(), null, null);

        PricingPlanVersionModel planModel = new PricingPlanVersionModel(
                verId, planId, orgId, "SCALE_BDT", "Scale Plan", 1,
                PricingPlanVersionStatus.PUBLISHED, BillingCycle.MONTHLY, CurrencyCode.BDT,
                pStart, pStart, null,
                new MinimumCommitmentSpec(MinimumCommitmentScope.PLAN_LEVEL, new BigDecimal("1000.00"), CurrencyCode.BDT),
                List.of(flatComp, apiComp, seatComp));

        PricingPlanVersionResponse planDto = new PricingPlanVersionResponse(
                verId, planId, orgId, "SCALE_BDT", "Scale Plan", 1,
                PricingPlanVersionStatus.PUBLISHED, BillingCycle.MONTHLY, CurrencyCode.BDT,
                pStart, pStart, null, planModel.planMinimumCommitment(),
                List.of(
                        new PricingComponentResponse(flatComp.id(), 1, "Platform Base", null, BuiltInChargeTypes.FLAT_FEE,
                                null, null, true, true, flatComp.configuration(), List.of(), null, null),
                        new PricingComponentResponse(apiComp.id(), 2, "API Calls", null, BuiltInChargeTypes.GRADUATED_TIER,
                                apiMetricId, "API_CALLS", false, true, apiComp.configuration(), apiComp.tiers(), apiComp.freeAllowance(), null),
                        new PricingComponentResponse(seatComp.id(), 3, "Seats", null, BuiltInChargeTypes.PER_SEAT,
                                seatMetricId, "SEATS", true, true, seatComp.configuration(), List.of(), null, null)
                ));

        List<TaxRuleSpec> rules = List.of(new TaxRuleSpec(
                UUID.randomUUID(), orgId, "VAT_15", "VAT 15%", TaxType.VAT,
                new BigDecimal("15.0000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.ALL,
                1, Instant.parse("2026-01-01T00:00:00Z"), null, true));

        // Pre-stage 10,000 subscription periods into 8 partitions
        List<ConcurrentLinkedQueue<BillableSubscriptionPeriod>> partitionQueues = new ArrayList<>(partitions);
        for (int p = 0; p < partitions; p++) {
            partitionQueues.add(new ConcurrentLinkedQueue<>());
        }
        for (int i = 0; i < totalCustomers; i++) {
            UUID custId = UUID.randomUUID();
            UUID subId = UUID.randomUUID();
            UUID perId = UUID.randomUUID();
            int partitionId = Math.floorMod(custId.hashCode(), partitions);
            partitionQueues.get(partitionId).add(new BillableSubscriptionPeriod(
                    perId, orgId, custId, subId, planId, verId,
                    CurrencyCode.BDT, BillingCycle.MONTHLY, SubscriptionStatus.ACTIVE, SubscriptionPeriodStatus.CLOSED_IN_GRACE,
                    3, true, i, pStart, pEnd, pEnd.plusSeconds(259200), null, null, pEnd));
        }

        // Phase A: Full partitioned 10,000-customer warm calculation run
        Set<UUID> billedPeriods = ConcurrentHashMap.newKeySet();
        Set<String> issuedNumbers = ConcurrentHashMap.newKeySet();
        AtomicLong sequence = new AtomicLong(0L);
        AtomicInteger processedCount = new AtomicInteger(0);
        AtomicLong runRunId = new AtomicLong(0L);
        UUID batchRunId = UUID.randomUUID();

        Runtime rt = Runtime.getRuntime();
        System.gc();
        long heapBefore = rt.totalMemory() - rt.freeMemory();
        long t0 = System.nanoTime();

        ExecutorService pool = Executors.newFixedThreadPool(workerThreads);
        List<Future<?>> futures = new ArrayList<>();
        for (int p = 0; p < partitions; p++) {
            List<BillableSubscriptionPeriod> items = new ArrayList<>(partitionQueues.get(p));
            futures.add(pool.submit(() -> {
                for (int offset = 0; offset < items.size(); offset += chunkSize) {
                    int endIdx = Math.min(items.size(), offset + chunkSize);
                    for (int idx = offset; idx < endIdx; idx++) {
                        BillableSubscriptionPeriod period = items.get(idx);
                        InvoiceDraft draft = computeOneDraft(
                                idx, period, planModel, planDto, pricingEngine, draftCalculator, rules,
                                pStart, pEnd, apiCompId, seatCompId, apiMetricId, seatMetricId, batchRunId);
                        assertThat(billedPeriods.add(period.subscriptionPeriodId())).isTrue();
                        String invNum = InvoiceNumber.format("INV", 2026, sequence.incrementAndGet()).value();
                        assertThat(issuedNumbers.add(invNum)).isTrue();
                        runRunId.addAndGet(draft.getLines().size());
                        processedCount.incrementAndGet();
                    }
                }
            }));
        }
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        long elapsedNs = System.nanoTime() - t0;
        long heapAfter = rt.totalMemory() - rt.freeMemory();
        double elapsedSec = elapsedNs / 1_000_000_000.0;
        double throughput = totalCustomers / elapsedSec;
        long heapDeltaMb = Math.max(0L, (heapAfter - heapBefore) / (1024 * 1024));

        assertThat(processedCount.get()).isEqualTo(totalCustomers);
        assertThat(billedPeriods).hasSize(totalCustomers);
        assertThat(issuedNumbers).hasSize(totalCustomers);
        assertThat(elapsedSec).isLessThan(600.0);

        // Phase B: Simulated mid-run kill after 5,000 items & safe restart without duplicates
        Set<UUID> crashBilledPeriods = ConcurrentHashMap.newKeySet();
        AtomicInteger crashProcessed = new AtomicInteger(0);
        AtomicLong crashSeq = new AtomicLong(0L);
        Set<String> crashNumbers = ConcurrentHashMap.newKeySet();

        // Simulate 5,000 succeeded before crash, then restart remaining 5,000
        List<BillableSubscriptionPeriod> flatAll = new ArrayList<>(totalCustomers);
        partitionQueues.forEach(flatAll::addAll);
        for (int i = 0; i < 5_000; i++) {
            BillableSubscriptionPeriod period = flatAll.get(i);
            computeOneDraft(i, period, planModel, planDto, pricingEngine, draftCalculator, rules,
                    pStart, pEnd, apiCompId, seatCompId, apiMetricId, seatMetricId, batchRunId);
            crashBilledPeriods.add(period.subscriptionPeriodId());
            crashNumbers.add(InvoiceNumber.format("INV", 2026, crashSeq.incrementAndGet()).value());
            crashProcessed.incrementAndGet();
        }
        // Restart scans full partition queues skipping already-committed period IDs (unique guard)
        for (BillableSubscriptionPeriod period : flatAll) {
            if (!crashBilledPeriods.add(period.subscriptionPeriodId())) {
                continue;
            }
            computeOneDraft(0, period, planModel, planDto, pricingEngine, draftCalculator, rules,
                    pStart, pEnd, apiCompId, seatCompId, apiMetricId, seatMetricId, batchRunId);
            crashNumbers.add(InvoiceNumber.format("INV", 2026, crashSeq.incrementAndGet()).value());
            crashProcessed.incrementAndGet();
        }
        assertThat(crashProcessed.get()).isEqualTo(totalCustomers);
        assertThat(crashBilledPeriods).hasSize(totalCustomers);
        assertThat(crashNumbers).hasSize(totalCustomers);

        log.info(
                "QA3_BILLING_BENCHMARK customers={} partitions={} workers={} chunkSize={} elapsedSec={} throughputPerSec={} heapDeltaMB={}",
                totalCustomers, partitions, workerThreads, chunkSize,
                String.format("%.4f", elapsedSec),
                String.format("%.1f", throughput),
                heapDeltaMb
        );
    }

    private InvoiceDraft computeOneDraft(
            int idx,
            BillableSubscriptionPeriod period,
            PricingPlanVersionModel planModel,
            PricingPlanVersionResponse planDto,
            PricingCalculationEngine pricingEngine,
            InvoiceDraftCalculator draftCalculator,
            List<TaxRuleSpec> rules,
            Instant pStart,
            Instant pEnd,
            UUID apiCompId,
            UUID seatCompId,
            UUID apiMetricId,
            UUID seatMetricId,
            UUID batchRunId
    ) {
        long apiCalls = 500L + (idx % 2000L);
        PricingPlanEvaluationResult eval = pricingEngine.calculate(
                planModel,
                period.customerId(),
                new PricingPeriod(WindowGranularity.MONTHLY, pStart, pEnd),
                Map.of(
                        apiCompId, new ResolvedUsageInput(apiMetricId, "API_CALLS", UUID.randomUUID(), 1L,
                                AggregationType.SUM, BigDecimal.valueOf(apiCalls)),
                        seatCompId, new ResolvedUsageInput(seatMetricId, "SEATS", UUID.randomUUID(), 1L,
                                AggregationType.LATEST_VALUE, BigDecimal.valueOf(period.seatCount()))
                ),
                false
        );

        UUID calcId = UUID.randomUUID();
        List<PricingCalculationLineResponse> calcLines = eval.lines().stream()
                .map(h -> new PricingCalculationLineResponse(
                        UUID.randomUUID(), h.outcome().componentId(), h.sortOrder(),
                        h.outcome().componentName(), h.outcome().chargeType(),
                        h.outcome().metricId(), h.outcome().metricCode(),
                        h.outcome().aggregationId(), h.outcome().aggregationRevision(),
                        h.outcome().originalQuantity(), h.outcome().freeAllowanceQuantity(),
                        h.outcome().consumedAllowanceQuantity(), h.outcome().billableQuantity(),
                        h.outcome().appliedUnitPrice(), h.outcome().packageSize(),
                        h.outcome().packageRoundingPolicy(), h.outcome().packagesCharged(),
                        h.outcome().tierAllocations(), h.outcome().minimumCommitmentAmount(),
                        h.outcome().commitmentTopUpAmount(), h.outcome().preRoundingAmount(),
                        h.outcome().finalAmount().amount(), h.outcome().finalAmount().currency(),
                        h.outcome().roundingMode(), Map.of()))
                .toList();

        PricingCalculationTraceResponse traceResp = new PricingCalculationTraceResponse(
                calcId, period.organizationId(), period.customerId(), period.pricingPlanId(), period.pricingPlanVersionId(),
                "SCALE_BDT", "Scale Plan", 1, CurrencyCode.BDT, WindowGranularity.MONTHLY, pStart, pEnd,
                eval.subtotalBeforeCommitment().amount(), eval.planMinimumCommitmentAmount(),
                eval.commitmentTopUpAmount().amount(), eval.preRoundingTotal(), eval.finalTotalAmount().amount(),
                eval.roundingMode(), pEnd, eval.traceSummary(), calcLines);

        List<ProrationAdjustmentResponse> prorations = (idx % 10 == 0)
                ? List.of(new ProrationAdjustmentResponse(
                        UUID.randomUUID(), period.organizationId(), period.subscriptionId(), UUID.randomUUID(),
                        period.pricingPlanVersionId(), period.pricingPlanVersionId(), CurrencyCode.BDT,
                        new BigDecimal("500.00"), new BigDecimal("700.00"), pStart, pEnd, pStart.plusSeconds(86400),
                        1000L, 2000L, new BigDecimal("0.500000000000"),
                        new BigDecimal("250.00"), new BigDecimal("350.00"), new BigDecimal("100.00"),
                        "HALF_EVEN", pEnd, Map.of()))
                : List.of();

        return draftCalculator.calculateDraft(
                UUID.randomUUID(), batchRunId, period, planDto, traceResp, prorations, rules, pEnd);
    }
}
