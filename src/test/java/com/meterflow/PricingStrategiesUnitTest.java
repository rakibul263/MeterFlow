package com.meterflow;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeCalculationContext;
import com.meterflow.catalogue.api.ChargeCalculationOutcome;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.FreeAllowanceSpec;
import com.meterflow.catalogue.api.MinimumCommitmentScope;
import com.meterflow.catalogue.api.MinimumCommitmentSpec;
import com.meterflow.catalogue.api.PackageRoundingPolicy;
import com.meterflow.catalogue.api.PricingPeriod;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.catalogue.api.ResolvedUsageInput;
import com.meterflow.catalogue.api.TierSpec;
import com.meterflow.catalogue.domain.CatalogueException;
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
import com.meterflow.shared.domain.CurrencyMismatchException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Exhaustive unit tests covering all 6 built-in pricing strategies, tier semantics,
 * package rounding policies, free allowances, minimum commitments, currency safety,
 * and end-to-end Composite/Visitor calculation pipeline invariants.
 */
class PricingStrategiesUnitTest {

    private static final UUID ORG_ID = UUID.fromString("019446a0-0000-7000-8000-000000000001");
    private static final UUID COMP_ID = UUID.fromString("019446a0-0000-7000-8000-000000000002");
    private static final UUID METRIC_ID = UUID.fromString("019446a0-0000-7000-8000-000000000003");
    private static final PricingPeriod MONTHLY_PERIOD = new PricingPeriod(
            WindowGranularity.MONTHLY,
            Instant.parse("2026-12-01T00:00:00Z"),
            Instant.parse("2027-01-01T00:00:00Z")
    );

    private final FlatFeePricingStrategy flatFee = new FlatFeePricingStrategy();
    private final PerUnitPricingStrategy perUnit = new PerUnitPricingStrategy();
    private final GraduatedTierPricingStrategy graduatedTier = new GraduatedTierPricingStrategy();
    private final VolumeTierPricingStrategy volumeTier = new VolumeTierPricingStrategy();
    private final PackagePricingStrategy packageStrategy = new PackagePricingStrategy();
    private final PerSeatPricingStrategy perSeat = new PerSeatPricingStrategy();

    private final ChargeCalculatorRegistry registry = new ChargeCalculatorRegistry(
            List.of(flatFee, perUnit, graduatedTier, volumeTier, packageStrategy, perSeat));
    private final PricingConfigurationValidator validator = new PricingConfigurationValidator(registry);
    private final PricingCalculationEngine engine = new PricingCalculationEngine(registry, validator);

    @Test
    void flatFeeComputesFixedAmountSupportsZeroUsageAndRejectsInvalidConfig() {
        var cfg = config(CurrencyCode.BDT, "500.00", null, null, null, null, null, true);
        ChargeCalculationOutcome outcome = flatFee.calculate(
                context(BuiltInChargeTypes.FLAT_FEE, CurrencyCode.BDT, cfg, List.of(), null, null, null));

        assertThat(outcome.finalAmount().amount()).isEqualByComparingTo("500.00");
        assertThat(outcome.finalAmount().currency()).isEqualTo(CurrencyCode.BDT);
        assertThat(outcome.originalQuantity()).isEqualByComparingTo("0");

        var usdMismatchCfg = config(CurrencyCode.USD, "500.00", null, null, null, null, null, true);
        assertThatThrownBy(() -> flatFee.calculate(
                context(BuiltInChargeTypes.FLAT_FEE, CurrencyCode.BDT, usdMismatchCfg, List.of(), null, null, null)))
                .isInstanceOf(CurrencyMismatchException.class);

        var negativeCfg = config(CurrencyCode.BDT, "-1.00", null, null, null, null, null, true);
        assertThatThrownBy(() -> flatFee.calculate(
                context(BuiltInChargeTypes.FLAT_FEE, CurrencyCode.BDT, negativeCfg, List.of(), null, null, null)))
                .isInstanceOf(CatalogueException.class);
    }

    @Test
    void perUnitSupportsIntegersDecimalsMicroRatesAndZeroUsage() {
        var bdtCfg = config(CurrencyCode.BDT, null, "0.50", null, null, null, null, true);
        assertThat(perUnit.calculate(
                context(BuiltInChargeTypes.PER_UNIT, CurrencyCode.BDT, bdtCfg, List.of(), null, null, usage("100")))
                .finalAmount().amount()).isEqualByComparingTo("50.00");
        assertThat(perUnit.calculate(
                context(BuiltInChargeTypes.PER_UNIT, CurrencyCode.BDT, bdtCfg, List.of(), null, null, usage("0")))
                .finalAmount().amount()).isEqualByComparingTo("0.00");

        var usdMicroCfg = config(CurrencyCode.USD, null, "0.000250", null, null, null, null, true);
        ChargeCalculationOutcome decimalOutcome = perUnit.calculate(
                context(BuiltInChargeTypes.PER_UNIT, CurrencyCode.USD, usdMicroCfg, List.of(), null, null, usage("1001.333333")));
        assertThat(decimalOutcome.preRoundingAmount()).isEqualByComparingTo("0.25033333325");
        assertThat(decimalOutcome.finalAmount().amount()).isEqualByComparingTo("0.25");
    }

    @Test
    void graduatedAndVolumeTiersBehaveDifferentlyAndValidateBoundaries() {
        List<TierSpec> tiers = List.of(
                new TierSpec(1, new BigDecimal("0"), new BigDecimal("1000"), new BigDecimal("0.50"), BigDecimal.ZERO),
                new TierSpec(2, new BigDecimal("1000"), new BigDecimal("5000"), new BigDecimal("0.30"), BigDecimal.ZERO),
                new TierSpec(3, new BigDecimal("5000"), null, new BigDecimal("0.20"), BigDecimal.ZERO)
        );
        var bdtCfg = config(CurrencyCode.BDT, null, null, null, null, null, null, true);

        // First tier exact boundary: 1,000 units
        ChargeCalculationOutcome gradAt1000 = graduatedTier.calculate(
                context(BuiltInChargeTypes.GRADUATED_TIER, CurrencyCode.BDT, bdtCfg, tiers, null, null, usage("1000")));
        assertThat(gradAt1000.finalAmount().amount()).isEqualByComparingTo("500.00");

        // One unit above boundary: 1,001 units -> 1000*0.50 + 1*0.30 = 500.30
        ChargeCalculationOutcome gradAt1001 = graduatedTier.calculate(
                context(BuiltInChargeTypes.GRADUATED_TIER, CurrencyCode.BDT, bdtCfg, tiers, null, null, usage("1001")));
        assertThat(gradAt1001.finalAmount().amount()).isEqualByComparingTo("500.30");

        // 6,000 units: 1000*0.50 + 4000*0.30 + 1000*0.20 = 1900.00 BDT
        ChargeCalculationOutcome gradAt6000 = graduatedTier.calculate(
                context(BuiltInChargeTypes.GRADUATED_TIER, CurrencyCode.BDT, bdtCfg, tiers, null, null, usage("6000")));
        assertThat(gradAt6000.finalAmount().amount()).isEqualByComparingTo("1900.00");
        assertThat(gradAt6000.tierAllocations()).hasSize(3);
        assertThat(gradAt6000.tierAllocations().get(0).allocatedQuantity()).isEqualByComparingTo("1000");
        assertThat(gradAt6000.tierAllocations().get(1).allocatedQuantity()).isEqualByComparingTo("4000");
        assertThat(gradAt6000.tierAllocations().get(2).allocatedQuantity()).isEqualByComparingTo("1000");

        // Volume tiers on same inputs
        assertThat(volumeTier.calculate(
                context(BuiltInChargeTypes.VOLUME_TIER, CurrencyCode.BDT, bdtCfg, tiers, null, null, usage("999")))
                .finalAmount().amount()).isEqualByComparingTo("499.50");
        assertThat(volumeTier.calculate(
                context(BuiltInChargeTypes.VOLUME_TIER, CurrencyCode.BDT, bdtCfg, tiers, null, null, usage("1000")))
                .finalAmount().amount()).isEqualByComparingTo("300.00");
        assertThat(volumeTier.calculate(
                context(BuiltInChargeTypes.VOLUME_TIER, CurrencyCode.BDT, bdtCfg, tiers, null, null, usage("1001")))
                .finalAmount().amount()).isEqualByComparingTo("300.30");

        // 6,000 units: ALL 6,000 * 0.20 = 1,200.00 BDT (explicitly distinct from 1,900.00 graduated)
        ChargeCalculationOutcome volAt6000 = volumeTier.calculate(
                context(BuiltInChargeTypes.VOLUME_TIER, CurrencyCode.BDT, bdtCfg, tiers, null, null, usage("6000")));
        assertThat(volAt6000.finalAmount().amount()).isEqualByComparingTo("1200.00");
        assertThat(volAt6000.finalAmount().amount()).isNotEqualByComparingTo(gradAt6000.finalAmount().amount());
        assertThat(volAt6000.tierAllocations().stream().filter(t -> t.selected()).count()).isEqualTo(1);

        // Overlapping & gapped tiers fail validation
        List<TierSpec> overlapping = List.of(
                new TierSpec(1, new BigDecimal("0"), new BigDecimal("1000"), new BigDecimal("0.50"), BigDecimal.ZERO),
                new TierSpec(2, new BigDecimal("999"), null, new BigDecimal("0.30"), BigDecimal.ZERO)
        );
        List<TierSpec> gapped = List.of(
                new TierSpec(1, new BigDecimal("0"), new BigDecimal("1000"), new BigDecimal("0.50"), BigDecimal.ZERO),
                new TierSpec(2, new BigDecimal("1001"), null, new BigDecimal("0.30"), BigDecimal.ZERO)
        );
        assertThatThrownBy(() -> PricingConfigurationValidator.validateContiguousTiers(overlapping))
                .isInstanceOf(CatalogueException.class);
        assertThatThrownBy(() -> PricingConfigurationValidator.validateContiguousTiers(gapped))
                .isInstanceOf(CatalogueException.class);
    }

    @Test
    void packagePricingAppliesExplicitPoliciesCorrectly() {
        var ceilCfg = config(CurrencyCode.BDT, null, null, "1000", "100.00", PackageRoundingPolicy.CEILING, null, true);
        var floorCfg = config(CurrencyCode.BDT, null, null, "1000", "100.00", PackageRoundingPolicy.FLOOR, null, true);
        var exactCfg = config(CurrencyCode.BDT, null, null, "1000", "100.00", PackageRoundingPolicy.EXACT_PRORATION, null, true);

        // Exact package size: 2000 -> 200.00
        assertThat(packageStrategy.calculate(
                context(BuiltInChargeTypes.PACKAGE, CurrencyCode.BDT, ceilCfg, List.of(), null, null, usage("2000")))
                .finalAmount().amount()).isEqualByComparingTo("200.00");

        // Partial package: 2500 -> CEILING 300.00, FLOOR 200.00, EXACT_PRORATION 250.00
        assertThat(packageStrategy.calculate(
                context(BuiltInChargeTypes.PACKAGE, CurrencyCode.BDT, ceilCfg, List.of(), null, null, usage("2500")))
                .finalAmount().amount()).isEqualByComparingTo("300.00");
        assertThat(packageStrategy.calculate(
                context(BuiltInChargeTypes.PACKAGE, CurrencyCode.BDT, floorCfg, List.of(), null, null, usage("2500")))
                .finalAmount().amount()).isEqualByComparingTo("200.00");
        assertThat(packageStrategy.calculate(
                context(BuiltInChargeTypes.PACKAGE, CurrencyCode.BDT, exactCfg, List.of(), null, null, usage("2500")))
                .finalAmount().amount()).isEqualByComparingTo("250.00");

        // Zero usage -> 0.00
        assertThat(packageStrategy.calculate(
                context(BuiltInChargeTypes.PACKAGE, CurrencyCode.BDT, ceilCfg, List.of(), null, null, usage("0")))
                .finalAmount().amount()).isEqualByComparingTo("0.00");

        // Invalid packageSize <= 0
        var invalidSize = config(CurrencyCode.BDT, null, null, "0", "100.00", PackageRoundingPolicy.CEILING, null, true);
        assertThatThrownBy(() -> packageStrategy.validateConfiguration(invalidSize, List.of()))
                .isInstanceOf(CatalogueException.class);
    }

    @Test
    void perSeatValidatesWholeSeatsAndComputesSeatTotals() {
        var cfg = config(CurrencyCode.BDT, null, null, null, null, null, "250.00", true);
        assertThat(perSeat.calculate(
                context(BuiltInChargeTypes.PER_SEAT, CurrencyCode.BDT, cfg, List.of(), null, null, usage("0")))
                .finalAmount().amount()).isEqualByComparingTo("0.00");
        assertThat(perSeat.calculate(
                context(BuiltInChargeTypes.PER_SEAT, CurrencyCode.BDT, cfg, List.of(), null, null, usage("1")))
                .finalAmount().amount()).isEqualByComparingTo("250.00");
        assertThat(perSeat.calculate(
                context(BuiltInChargeTypes.PER_SEAT, CurrencyCode.BDT, cfg, List.of(), null, null, usage("12.000000")))
                .finalAmount().amount()).isEqualByComparingTo("3000.00");

        assertThatThrownBy(() -> perSeat.calculate(
                context(BuiltInChargeTypes.PER_SEAT, CurrencyCode.BDT, cfg, List.of(), null, null, usage("12.5"))))
                .isInstanceOf(CatalogueException.class);
    }

    @Test
    void freeAllowanceDeductsOnceBeforeTierAllocationAndEnforcesWindowAlignment() {
        var unitCfg = config(CurrencyCode.BDT, null, "0.50", null, null, null, null, true);
        var allowance = new FreeAllowanceSpec(new BigDecimal("1000"), WindowGranularity.MONTHLY, false);

        // Below, equal, above, zero
        ChargeCalculationOutcome below = perUnit.calculate(
                context(BuiltInChargeTypes.PER_UNIT, CurrencyCode.BDT, unitCfg, List.of(), allowance, null, usage("800")));
        assertThat(below.consumedAllowanceQuantity()).isEqualByComparingTo("800");
        assertThat(below.billableQuantity()).isEqualByComparingTo("0");
        assertThat(below.finalAmount().amount()).isEqualByComparingTo("0.00");

        ChargeCalculationOutcome equal = perUnit.calculate(
                context(BuiltInChargeTypes.PER_UNIT, CurrencyCode.BDT, unitCfg, List.of(), allowance, null, usage("1000")));
        assertThat(equal.consumedAllowanceQuantity()).isEqualByComparingTo("1000");
        assertThat(equal.billableQuantity()).isEqualByComparingTo("0");
        assertThat(equal.finalAmount().amount()).isEqualByComparingTo("0.00");

        ChargeCalculationOutcome above = perUnit.calculate(
                context(BuiltInChargeTypes.PER_UNIT, CurrencyCode.BDT, unitCfg, List.of(), allowance, null, usage("1500")));
        assertThat(above.consumedAllowanceQuantity()).isEqualByComparingTo("1000");
        assertThat(above.billableQuantity()).isEqualByComparingTo("500");
        assertThat(above.finalAmount().amount()).isEqualByComparingTo("250.00");

        // Re-running on same raw input never double-applies allowance
        ChargeCalculationOutcome repeat = perUnit.calculate(
                context(BuiltInChargeTypes.PER_UNIT, CurrencyCode.BDT, unitCfg, List.of(), allowance, null, usage("1500")));
        assertThat(repeat.billableQuantity()).isEqualByComparingTo("500");

        // Allowance applied before graduated tiers: 2000 raw - 1000 free = 1000 billable strictly inside Tier 1 (1000*0.50 = 500)
        List<TierSpec> tiers = List.of(
                new TierSpec(1, new BigDecimal("0"), new BigDecimal("1000"), new BigDecimal("0.50"), BigDecimal.ZERO),
                new TierSpec(2, new BigDecimal("1000"), null, new BigDecimal("0.30"), BigDecimal.ZERO)
        );
        var tierCfg = config(CurrencyCode.BDT, null, null, null, null, null, null, true);
        ChargeCalculationOutcome gradWithAllowance = graduatedTier.calculate(
                context(BuiltInChargeTypes.GRADUATED_TIER, CurrencyCode.BDT, tierCfg, tiers, allowance, null, usage("2000")));
        assertThat(gradWithAllowance.billableQuantity()).isEqualByComparingTo("1000");
        assertThat(gradWithAllowance.finalAmount().amount()).isEqualByComparingTo("500.00");
        assertThat(gradWithAllowance.tierAllocations().get(1).allocatedQuantity()).isEqualByComparingTo("0");

        // Window mismatch check prevents applying monthly allowance in daily window repeatedly
        PricingPeriod dailyPeriod = new PricingPeriod(
                WindowGranularity.DAILY,
                Instant.parse("2026-12-01T00:00:00Z"),
                Instant.parse("2026-12-02T00:00:00Z")
        );
        assertThatThrownBy(() -> perUnit.calculate(new ChargeCalculationContext(
                ORG_ID, COMP_ID, "API", BuiltInChargeTypes.PER_UNIT, CurrencyCode.BDT,
                dailyPeriod, unitCfg, List.of(), allowance, null, usage("500"))))
                .isInstanceOf(CatalogueException.class);
    }

    @Test
    void minimumCommitmentEnforcesPlanAndComponentMonetaryMinimums() {
        var flatCompId = UUID.randomUUID();
        var unitCompId = UUID.randomUUID();
        var planId = UUID.randomUUID();
        var versionId = UUID.randomUUID();

        var version = new PricingPlanVersionModel(
                versionId, planId, ORG_ID, "PRO_BDT", "Pro BDT", 1,
                PricingPlanVersionStatus.PUBLISHED, BillingCycle.MONTHLY, CurrencyCode.BDT,
                null, Instant.now(), null,
                new MinimumCommitmentSpec(MinimumCommitmentScope.PLAN_LEVEL, new BigDecimal("1000.00"), CurrencyCode.BDT),
                List.of(
                        new PricingComponentModel(
                                flatCompId, 1, "Platform Fee", null, BuiltInChargeTypes.FLAT_FEE,
                                null, null, true, true,
                                config(CurrencyCode.BDT, "500.00", null, null, null, null, null, true),
                                List.of(), null, null),
                        new PricingComponentModel(
                                unitCompId, 2, "API Calls", null, BuiltInChargeTypes.PER_UNIT,
                                METRIC_ID, "API_CALLS", false, true,
                                config(CurrencyCode.BDT, null, "0.50", null, null, null, null, true),
                                List.of(), null, null)
                )
        );

        // Usage 400 -> 500 + 200 = 700 < 1000 minimum -> topUp 300, final 1000.00
        PricingPlanEvaluationResult below = engine.calculate(
                version, UUID.randomUUID(), MONTHLY_PERIOD,
                Map.of(unitCompId, usage("400")), false);
        assertThat(below.subtotalBeforeCommitment().amount()).isEqualByComparingTo("700.00");
        assertThat(below.commitmentTopUpAmount().amount()).isEqualByComparingTo("300.00");
        assertThat(below.finalTotalAmount().amount()).isEqualByComparingTo("1000.00");

        // Usage 1000 -> 500 + 500 = 1000 == 1000 minimum -> topUp 0, final 1000.00
        PricingPlanEvaluationResult equal = engine.calculate(
                version, UUID.randomUUID(), MONTHLY_PERIOD,
                Map.of(unitCompId, usage("1000")), false);
        assertThat(equal.commitmentTopUpAmount().amount()).isEqualByComparingTo("0.00");
        assertThat(equal.finalTotalAmount().amount()).isEqualByComparingTo("1000.00");

        // Usage 2000 -> 500 + 1000 = 1500 > 1000 minimum -> topUp 0, final 1500.00
        PricingPlanEvaluationResult above = engine.calculate(
                version, UUID.randomUUID(), MONTHLY_PERIOD,
                Map.of(unitCompId, usage("2000")), false);
        assertThat(above.commitmentTopUpAmount().amount()).isEqualByComparingTo("0.00");
        assertThat(above.finalTotalAmount().amount()).isEqualByComparingTo("1500.00");
    }

    private ChargeCalculationContext context(
            String chargeType,
            CurrencyCode currency,
            ChargeConfigurationSpec cfg,
            List<TierSpec> tiers,
            FreeAllowanceSpec allowance,
            MinimumCommitmentSpec commitment,
            ResolvedUsageInput usageInput
    ) {
        return new ChargeCalculationContext(
                ORG_ID, COMP_ID, "Component", chargeType, currency, MONTHLY_PERIOD,
                cfg, tiers, allowance, commitment, usageInput
        );
    }

    private ResolvedUsageInput usage(String quantity) {
        return new ResolvedUsageInput(
                METRIC_ID, "API_REQUESTS", UUID.randomUUID(), 1L, AggregationType.SUM, new BigDecimal(quantity));
    }

    private ChargeConfigurationSpec config(
            CurrencyCode currency,
            String flatAmount,
            String unitPrice,
            String pkgSize,
            String pkgPrice,
            PackageRoundingPolicy policy,
            String seatPrice,
            boolean intSeats
    ) {
        return new ChargeConfigurationSpec(
                currency,
                flatAmount != null ? new BigDecimal(flatAmount) : null,
                unitPrice != null ? new BigDecimal(unitPrice) : null,
                pkgSize != null ? new BigDecimal(pkgSize) : null,
                pkgPrice != null ? new BigDecimal(pkgPrice) : null,
                policy,
                seatPrice != null ? new BigDecimal(seatPrice) : null,
                intSeats,
                Map.of()
        );
    }
}
