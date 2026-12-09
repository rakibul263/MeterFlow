package com.meterflow.livespend;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.PackageRoundingPolicy;
import com.meterflow.catalogue.api.PricingCalculationLineResponse;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.invoicing.api.EstimatedTaxLineResponse;
import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxCategoryScope;
import com.meterflow.invoicing.api.TaxEstimateResponse;
import com.meterflow.invoicing.api.TaxType;
import com.meterflow.livespend.api.EstimateFreshnessStatus;
import com.meterflow.livespend.domain.BudgetThresholdCalculator;
import com.meterflow.livespend.domain.LiveSpendErrorCode;
import com.meterflow.livespend.domain.LiveSpendException;
import com.meterflow.livespend.domain.SpendCalculationAggregator;
import com.meterflow.livespend.domain.SpendFreshnessEvaluator;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.MetricResponse;
import com.meterflow.metering.api.MetricStatus;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.subscription.api.ProrationAdjustmentResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LiveSpendDomainAndThresholdTest {

    private final BudgetThresholdCalculator thresholdCalculator = new BudgetThresholdCalculator();
    private final SpendFreshnessEvaluator freshnessEvaluator = new SpendFreshnessEvaluator();
    private final SpendCalculationAggregator aggregator = new SpendCalculationAggregator();

    @Test
    void normalizesDefaultAndCustomThresholdsAndDetectsSingleJumpMultiCrossingsInOrder() {
        assertThat(thresholdCalculator.normalizeThresholds(null)).containsExactly(50, 80, 100);
        assertThat(thresholdCalculator.normalizeThresholds(List.of(100, 25, 80, 50)))
                .containsExactly(25, 50, 80, 100);

        assertThatThrownBy(() -> thresholdCalculator.normalizeThresholds(List.of()))
                .isInstanceOf(LiveSpendException.class)
                .extracting(ex -> ((LiveSpendException) ex).getErrorCode())
                .isEqualTo(LiveSpendErrorCode.INVALID_BUDGET_CONFIGURATION);

        assertThatThrownBy(() -> thresholdCalculator.normalizeThresholds(List.of(50, 50)))
                .isInstanceOf(LiveSpendException.class);

        // Percentage calculation using DECIMAL128 -> HALF_EVEN scale 4
        BigDecimal pctBelow = thresholdCalculator.computeConsumptionPercentage(
                new BigDecimal("149.99"), new BigDecimal("300.00"));
        assertThat(pctBelow).isEqualByComparingTo("49.9967");
        assertThat(thresholdCalculator.findCrossedThresholdsAscending(
                List.of(50, 80, 100), pctBelow, Set.of())).isEmpty();

        // Single jump directly from 0% to 105% fires 50, 80, 100 in ascending order
        BigDecimal pctJump = thresholdCalculator.computeConsumptionPercentage(
                new BigDecimal("525.00"), new BigDecimal("500.00"));
        assertThat(pctJump).isEqualByComparingTo("105.0000");
        assertThat(thresholdCalculator.computeRemainingBudget(
                new BigDecimal("500.00"), new BigDecimal("525.00"), CurrencyCode.BDT))
                .isEqualByComparingTo("0.00");
        assertThat(thresholdCalculator.findCrossedThresholdsAscending(
                List.of(100, 50, 80), pctJump, Set.of()))
                .containsExactly(50, 80, 100);

        // Already triggered thresholds are never re-fired even after downward correction + climb
        assertThat(thresholdCalculator.findCrossedThresholdsAscending(
                List.of(50, 80, 100), new BigDecimal("85.0000"), Set.of(50, 80)))
                .isEmpty();

        // Negative net consumption clamps cleanly to 0%
        assertThat(thresholdCalculator.computeConsumptionPercentage(
                new BigDecimal("-40.00"), new BigDecimal("500.00")))
                .isEqualByComparingTo("0.0000");
    }

    @Test
    void evaluatesFreshnessAndAggregatesChargesWithInclusiveTaxAndCredits() {
        Instant now = Instant.parse("2026-12-09T12:00:00Z");
        assertThat(freshnessEvaluator.status(false, now.minusSeconds(59), now, Duration.ofSeconds(60)))
                .isEqualTo(EstimateFreshnessStatus.FRESH);
        assertThat(freshnessEvaluator.status(false, now.minusSeconds(61), now, Duration.ofSeconds(60)))
                .isEqualTo(EstimateFreshnessStatus.STALE);
        assertThat(freshnessEvaluator.status(true, now, now, Duration.ofSeconds(60)))
                .isEqualTo(EstimateFreshnessStatus.REFRESH_REQUIRED);

        UUID orgId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID verId = UUID.randomUUID();
        UUID flatCompId = UUID.randomUUID();
        UUID usageCompId = UUID.randomUUID();
        UUID pkgCompId = UUID.randomUUID();
        UUID apiMetricId = UUID.randomUUID();
        UUID smsMetricId = UUID.randomUUID();

        PricingPlanVersionResponse planVersion = new PricingPlanVersionResponse(
                verId, planId, orgId, "PRO", "Pro BDT", 1, PricingPlanVersionStatus.PUBLISHED,
                BillingCycle.MONTHLY, CurrencyCode.BDT, now.minusSeconds(86400), now, null, null,
                List.of(
                        new PricingComponentResponse(flatCompId, 1, "Base Fee", null, BuiltInChargeTypes.FLAT_FEE,
                                null, null, true, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, new BigDecimal("1000.00"), null, null, null, null, null, false, null),
                                List.of(), null, null),
                        new PricingComponentResponse(usageCompId, 2, "API Calls", null, BuiltInChargeTypes.PER_UNIT,
                                apiMetricId, "API_CALLS", false, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, new BigDecimal("1.00"), null, null, null, null, false, null),
                                List.of(), null, null),
                        new PricingComponentResponse(pkgCompId, 3, "SMS Packs", null, BuiltInChargeTypes.PACKAGE,
                                smsMetricId, "SMS_SENT", false, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, null, new BigDecimal("100"), new BigDecimal("50.00"), PackageRoundingPolicy.CEILING, null, false, null),
                                List.of(), null, null)
                )
        );

        PricingCalculationTraceResponse trace = new PricingCalculationTraceResponse(
                UUID.randomUUID(), orgId, customerId, planId, verId, "PRO", "Pro BDT", 1,
                CurrencyCode.BDT, WindowGranularity.MONTHLY, now.minusSeconds(3600), now,
                new BigDecimal("1300.00"), new BigDecimal("1500.00"), new BigDecimal("200.00"),
                new BigDecimal("1500.00"), new BigDecimal("1500.00"), "HALF_EVEN", now, Map.of(),
                List.of(
                        new PricingCalculationLineResponse(UUID.randomUUID(), flatCompId, 1, "Base Fee",
                                BuiltInChargeTypes.FLAT_FEE, null, null, null, null,
                                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                                null, null, null, null, List.of(), null, null,
                                new BigDecimal("1000.00"), new BigDecimal("1000.00"), CurrencyCode.BDT, "HALF_EVEN", Map.of()),
                        new PricingCalculationLineResponse(UUID.randomUUID(), usageCompId, 2, "API Calls",
                                BuiltInChargeTypes.PER_UNIT, apiMetricId, "API_CALLS", UUID.randomUUID(), 1L,
                                new BigDecimal("200"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("200"),
                                new BigDecimal("1.00"), null, null, null, List.of(), null, null,
                                new BigDecimal("200.00"), new BigDecimal("200.00"), CurrencyCode.BDT, "HALF_EVEN", Map.of()),
                        new PricingCalculationLineResponse(UUID.randomUUID(), pkgCompId, 3, "SMS Packs",
                                BuiltInChargeTypes.PACKAGE, smsMetricId, "SMS_SENT", UUID.randomUUID(), 1L,
                                new BigDecimal("120"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("120"),
                                new BigDecimal("50.00"), new BigDecimal("100"), PackageRoundingPolicy.CEILING, new BigDecimal("2"), List.of(),
                                null, null, new BigDecimal("100.00"), new BigDecimal("100.00"), CurrencyCode.BDT, "HALF_EVEN", Map.of())
                )
        );

        Map<UUID, MetricResponse> metrics = Map.of(
                apiMetricId, new MetricResponse(apiMetricId, orgId, "API_CALLS", "API_CALLS", "API Requests", null,
                        "requests", AggregationType.SUM, null, null, MetricStatus.ACTIVE, true, List.of(), Map.of(), 0L, now, now),
                smsMetricId, new MetricResponse(smsMetricId, orgId, "SMS_SENT", "SMS_SENT", "SMS Messages", null,
                        "messages", AggregationType.SUM, null, null, MetricStatus.ACTIVE, true, List.of(), Map.of(), 0L, now, now)
        );

        ProrationAdjustmentResponse proration = new ProrationAdjustmentResponse(
                UUID.randomUUID(), orgId, UUID.randomUUID(), UUID.randomUUID(), verId, verId,
                CurrencyCode.BDT, new BigDecimal("1000.00"), new BigDecimal("1200.00"),
                now.minusSeconds(3600), now, now.minusSeconds(1800),
                1800L, 3600L, new BigDecimal("0.500000"),
                new BigDecimal("100.00"), new BigDecimal("200.00"), new BigDecimal("100.00"),
                "HALF_EVEN", now, Map.of()
        );

        SpendCalculationAggregator.PreTaxAssembly preTax = aggregator.assemblePreTaxAndTaxInputs(
                planVersion, trace, List.of(proration), metrics);

        assertThat(preTax.recurringCharges()).isEqualByComparingTo("1000.00");
        assertThat(preTax.usageCharges()).isEqualByComparingTo("200.00");
        assertThat(preTax.packageCharges()).isEqualByComparingTo("100.00");
        assertThat(preTax.commitmentImpact()).isEqualByComparingTo("200.00");
        assertThat(preTax.prorationAmount()).isEqualByComparingTo("100.00");
        assertThat(preTax.preTaxGrossAmount()).isEqualByComparingTo("1600.00");
        assertThat(preTax.metricBreakdown()).hasSize(2);
        assertThat(preTax.metricBreakdown().get(0).unit()).isEqualTo("requests");
        assertThat(preTax.metricBreakdown().get(1).unit()).isEqualTo("messages");

        TaxEstimateResponse taxEstimate = new TaxEstimateResponse(
                true, CurrencyCode.BDT, now,
                new BigDecimal("1600.00"), new BigDecimal("240.00"), new BigDecimal("1840.00"),
                List.of(new EstimatedTaxLineResponse(UUID.randomUUID(), "BD_VAT", "VAT 15%",
                        TaxType.VAT, new BigDecimal("15.0000"), TaxCalculationMode.EXCLUSIVE,
                        TaxCategoryScope.ALL, new BigDecimal("1600.00"), new BigDecimal("240.00"))),
                "ok"
        );

        SpendCalculationAggregator.FinalEstimateAmounts finals = aggregator.finalizeAmounts(
                CurrencyCode.BDT, preTax, taxEstimate, new BigDecimal("500.00"));
        assertThat(finals.preTaxSubtotalAmount()).isEqualByComparingTo("1600.00");
        assertThat(finals.estimatedTaxAmount()).isEqualByComparingTo("240.00");
        assertThat(finals.totalBeforeCreditsAmount()).isEqualByComparingTo("1840.00");
        assertThat(finals.eligibleCreditBalance()).isEqualByComparingTo("500.00");
        assertThat(finals.estimatedCreditOffset()).isEqualByComparingTo("500.00");
        assertThat(finals.estimatedAmountDue()).isEqualByComparingTo("1340.00");
    }
}
