package com.meterflow;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.PackageRoundingPolicy;
import com.meterflow.catalogue.api.PricingCalculationLineResponse;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.invoicing.api.InvoiceLineType;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxCategoryScope;
import com.meterflow.invoicing.api.TaxType;
import com.meterflow.invoicing.domain.BillingPeriod;
import com.meterflow.invoicing.domain.InvoiceDraft;
import com.meterflow.invoicing.domain.InvoiceDraftCalculator;
import com.meterflow.invoicing.domain.InvoiceLineDraft;
import com.meterflow.invoicing.domain.InvoiceNumber;
import com.meterflow.invoicing.domain.InvoiceStateMachine;
import com.meterflow.invoicing.domain.InvoiceTotals;
import com.meterflow.invoicing.domain.InvoiceTraceVisitor;
import com.meterflow.invoicing.domain.InvoicingErrorCode;
import com.meterflow.invoicing.domain.InvoicingException;
import com.meterflow.invoicing.domain.TaxCalculator;
import com.meterflow.invoicing.domain.TaxRuleSpec;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import com.meterflow.subscription.api.BillableSubscriptionPeriod;
import com.meterflow.subscription.api.ProrationAdjustmentResponse;
import com.meterflow.subscription.api.SubscriptionPeriodStatus;
import com.meterflow.subscription.api.SubscriptionStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Exhaustive pure domain tests covering Phase 7 invoice totals, tax/VAT engine,
 * HALF_EVEN rounding, negative proration handling, state machine immutability, and invoice numbering.
 */
class InvoicingDomainAndTaxTest {

    private final TaxCalculator taxCalculator = new TaxCalculator();
    private final InvoiceDraftCalculator draftCalculator = new InvoiceDraftCalculator(taxCalculator, new InvoiceTraceVisitor());
    private final InvoiceStateMachine stateMachine = new InvoiceStateMachine();

    @Test
    void computesExclusiveInclusiveZeroNonTaxableEffectiveDatedAndMultiRuleTaxesSafely() {
        UUID orgId = UUID.randomUUID();
        Instant pStart = Instant.parse("2026-04-01T00:00:00Z");
        Instant pEnd = Instant.parse("2026-05-01T00:00:00Z");

        InvoiceLineDraft taxableUsage = line(1, InvoiceLineType.USAGE_CHARGE, "1000.00", true, CurrencyCode.BDT);
        InvoiceLineDraft exemptFee = line(2, InvoiceLineType.RECURRING_FEE, "200.00", false, CurrencyCode.BDT);

        // Effective 15% VAT + expired 10% old VAT -> only 15% applies, exempt line excluded
        TaxRuleSpec activeVat = new TaxRuleSpec(
                UUID.randomUUID(), orgId, "BD_VAT", "Bangladesh VAT", TaxType.VAT,
                new BigDecimal("15.0000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.ALL,
                1, Instant.parse("2026-01-01T00:00:00Z"), null, true);
        TaxRuleSpec expiredVat = new TaxRuleSpec(
                UUID.randomUUID(), orgId, "OLD_VAT", "Expired VAT", TaxType.VAT,
                new BigDecimal("10.0000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.ALL,
                2, Instant.parse("2024-01-01T00:00:00Z"), Instant.parse("2026-05-01T00:00:00Z"), true); // exclusive effectiveTo == pEnd -> excluded!
        TaxRuleSpec usageLevy = new TaxRuleSpec(
                UUID.randomUUID(), orgId, "GREEN_LEVY", "Usage Levy", TaxType.OTHER,
                new BigDecimal("2.5000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.USAGE_CHARGE,
                3, Instant.parse("2026-04-01T00:00:00Z"), null, true);

        var res = taxCalculator.calculate(List.of(taxableUsage, exemptFee), List.of(activeVat, expiredVat, usageLevy), pEnd, CurrencyCode.BDT);
        assertThat(res.taxLines()).hasSize(2);
        // 15% of 1000.00 = 150.00; 2.5% of 1000.00 = 25.00; total = 175.00
        assertThat(res.totalTaxAmount().amount()).isEqualByComparingTo("175.00");

        // Zero tax when no rules match or zero basis
        var emptyTax = taxCalculator.calculate(List.of(exemptFee), List.of(activeVat), pEnd, CurrencyCode.BDT);
        assertThat(emptyTax.totalTaxAmount().amount()).isEqualByComparingTo("0.00");

        // Banker's HALF_EVEN tie: 0.15 * 0.10 = 0.015 -> 0.02; 0.05 * 0.10 = 0.005 -> 0.00
        TaxRuleSpec tenPct = new TaxRuleSpec(
                UUID.randomUUID(), orgId, "TEN_PCT", "10%", TaxType.VAT,
                new BigDecimal("10.0000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.ALL,
                1, pStart, null, true);
        assertThat(taxCalculator.calculate(
                List.of(line(1, InvoiceLineType.USAGE_CHARGE, "0.15", true, CurrencyCode.USD)),
                List.of(tenPct), pEnd, CurrencyCode.USD).totalTaxAmount().amount()).isEqualByComparingTo("0.02");
        assertThat(taxCalculator.calculate(
                List.of(line(1, InvoiceLineType.USAGE_CHARGE, "0.05", true, CurrencyCode.USD)),
                List.of(tenPct), pEnd, CurrencyCode.USD).totalTaxAmount().amount()).isEqualByComparingTo("0.00");

        // Duplicate active rule code prevention (guards accidental double taxation)
        TaxRuleSpec dupVat = new TaxRuleSpec(
                UUID.randomUUID(), orgId, "BD_VAT", "Duplicate VAT", TaxType.VAT,
                new BigDecimal("15.0000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.ALL,
                2, Instant.parse("2026-02-01T00:00:00Z"), null, true);
        assertThatThrownBy(() -> taxCalculator.calculate(List.of(taxableUsage), List.of(activeVat, dupVat), pEnd, CurrencyCode.BDT))
                .isInstanceOf(InvoicingException.class)
                .satisfies(e -> assertThat(((InvoicingException) e).getErrorCode())
                        .isEqualTo(InvoicingErrorCode.INVALID_TAX_CONFIGURATION));

        // Negative net taxable basis floors VAT to 0.00 cleanly (never negative VAT)
        InvoiceLineDraft negativeProration = line(3, InvoiceLineType.PRORATION_ADJUSTMENT, "-1500.00", true, CurrencyCode.BDT);
        var negRes = taxCalculator.calculate(List.of(taxableUsage, negativeProration), List.of(activeVat), pEnd, CurrencyCode.BDT);
        assertThat(negRes.totalTaxAmount().amount()).isEqualByComparingTo("0.00");
    }

    @Test
    void buildsTraceableDraftWithMixedLineTypesNegativeProrationMinimumTopUpAndCurrencyGuards() {
        UUID orgId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID subId = UUID.randomUUID();
        UUID periodId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID verId = UUID.randomUUID();
        UUID calcId = UUID.randomUUID();
        UUID compFlat = UUID.randomUUID();
        UUID compGrad = UUID.randomUUID();
        UUID aggId = UUID.randomUUID();
        UUID prorationId = UUID.randomUUID();

        Instant start = Instant.parse("2026-04-01T00:00:00Z");
        Instant end = Instant.parse("2026-05-01T00:00:00Z");

        BillableSubscriptionPeriod period = new BillableSubscriptionPeriod(
                periodId, orgId, custId, subId, planId, verId,
                CurrencyCode.BDT, BillingCycle.MONTHLY, SubscriptionStatus.ACTIVE, SubscriptionPeriodStatus.CLOSED_IN_GRACE,
                2, true, 0, start, end, end.plusSeconds(259200), null, null, end);

        PricingPlanVersionResponse planVer = new PricingPlanVersionResponse(
                verId, planId, orgId, "PRO", "Pro BDT", 1, PricingPlanVersionStatus.PUBLISHED,
                BillingCycle.MONTHLY, CurrencyCode.BDT, start, start, null, null,
                List.of(
                        new PricingComponentResponse(compFlat, 1, "Platform", null, BuiltInChargeTypes.FLAT_FEE,
                                null, null, true, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, new BigDecimal("500.00"), null, null, null, null, null, false, null),
                                List.of(), null, null),
                        new PricingComponentResponse(compGrad, 2, "API Tier", null, BuiltInChargeTypes.GRADUATED_TIER,
                                UUID.randomUUID(), "API_CALLS", false, true,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, null, null, null, PackageRoundingPolicy.CEILING, null, false, null),
                                List.of(), null, null)
                ));

        PricingCalculationTraceResponse trace = new PricingCalculationTraceResponse(
                calcId, orgId, custId, planId, verId, "PRO", "Pro BDT", 1,
                CurrencyCode.BDT, WindowGranularity.MONTHLY, start, end,
                new BigDecimal("800.00"), new BigDecimal("1000.00"), new BigDecimal("200.00"),
                new BigDecimal("1000.00"), new BigDecimal("1000.00"), "HALF_EVEN", end, Map.of(),
                List.of(
                        new PricingCalculationLineResponse(UUID.randomUUID(), compFlat, 1, "Platform", BuiltInChargeTypes.FLAT_FEE,
                                null, null, null, null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                                null, null, null, null, List.of(), null, BigDecimal.ZERO,
                                new BigDecimal("500.00"), new BigDecimal("500.00"), CurrencyCode.BDT, "HALF_EVEN", Map.of()),
                        new PricingCalculationLineResponse(UUID.randomUUID(), compGrad, 2, "API Tier", BuiltInChargeTypes.GRADUATED_TIER,
                                UUID.randomUUID(), "API_CALLS", aggId, 3L, new BigDecimal("600"), BigDecimal.ZERO,
                                BigDecimal.ZERO, new BigDecimal("600"), null, null, null, null, List.of(), null, BigDecimal.ZERO,
                                new BigDecimal("300.00"), new BigDecimal("300.00"), CurrencyCode.BDT, "HALF_EVEN", Map.of())
                ));

        // Negative downgrade proration adjustment of -100.00 BDT (500 + 300 + 200 commitment top-up - 100 proration = 900.00)
        ProrationAdjustmentResponse negativeProration = new ProrationAdjustmentResponse(
                prorationId, orgId, subId, UUID.randomUUID(), verId, verId, CurrencyCode.BDT,
                new BigDecimal("500.00"), new BigDecimal("300.00"), start, end, start.plusSeconds(864000),
                1000L, 2000L, new BigDecimal("0.500000000000"),
                new BigDecimal("250.00"), new BigDecimal("150.00"), new BigDecimal("-100.00"),
                "HALF_EVEN", end, Map.of());

        TaxRuleSpec vat = new TaxRuleSpec(
                UUID.randomUUID(), orgId, "VAT_15", "VAT 15%", TaxType.VAT,
                new BigDecimal("15.0000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.ALL,
                1, start, null, true);

        InvoiceDraft draft = draftCalculator.calculateDraft(
                UUID.randomUUID(), UUID.randomUUID(), period, planVer, trace,
                List.of(negativeProration), List.of(vat), end);

        assertThat(draft.getLines()).hasSize(4);
        assertThat(draft.getLines().get(0).lineType()).isEqualTo(InvoiceLineType.RECURRING_FEE);
        assertThat(draft.getLines().get(0).unitPrice()).isNull(); // Flat fee has no single unit price
        assertThat(draft.getLines().get(1).lineType()).isEqualTo(InvoiceLineType.USAGE_CHARGE);
        assertThat(draft.getLines().get(1).usageAggregationId()).isEqualTo(aggId);
        assertThat(draft.getLines().get(2).lineType()).isEqualTo(InvoiceLineType.OTHER_CONFIGURED_CHARGE); // Commitment top-up
        assertThat(draft.getLines().get(3).lineType()).isEqualTo(InvoiceLineType.PRORATION_ADJUSTMENT);
        assertThat(draft.getLines().get(3).netAmount().amount()).isEqualByComparingTo("-100.00");

        // Subtotal = 900.00, 15% VAT = 135.00, GrandTotal = 1035.00
        assertThat(draft.getTotals().subtotal().amount()).isEqualByComparingTo("900.00");
        assertThat(draft.getTotals().taxTotal().amount()).isEqualByComparingTo("135.00");
        assertThat(draft.getTotals().grandTotal().amount()).isEqualByComparingTo("1035.00");
        assertThat(draft.getConsumedProrationIds()).containsExactly(prorationId);

        // Currency mismatch guard on proration adjustment
        ProrationAdjustmentResponse usdMismatch = new ProrationAdjustmentResponse(
                UUID.randomUUID(), orgId, subId, UUID.randomUUID(), verId, verId, CurrencyCode.USD,
                new BigDecimal("100.00"), new BigDecimal("50.00"), start, end, start,
                100L, 200L, BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ONE, "HALF_EVEN", end, Map.of());
        assertThatThrownBy(() -> draftCalculator.calculateDraft(
                UUID.randomUUID(), UUID.randomUUID(), period, planVer, trace,
                List.of(usdMismatch), List.of(vat), end))
                .isInstanceOf(InvoicingException.class)
                .satisfies(e -> assertThat(((InvoicingException) e).getErrorCode())
                        .isEqualTo(InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION));
    }

    @Test
    void enforcesStateMachineImmutabilityTotalsIdentityAndInvoiceNumberFormatting() {
        assertThat(stateMachine.assertFinalizable(InvoiceStatus.DRAFT)).isEqualTo(InvoiceStatus.FINALIZED);
        assertThat(stateMachine.assertVoidable(InvoiceStatus.DRAFT)).isEqualTo(InvoiceStatus.VOIDED);
        stateMachine.assertRecalculatable(InvoiceStatus.DRAFT);

        assertThatThrownBy(() -> stateMachine.assertFinalizable(InvoiceStatus.FINALIZED))
                .isInstanceOf(InvoicingException.class)
                .satisfies(e -> assertThat(((InvoicingException) e).getErrorCode())
                        .isEqualTo(InvoicingErrorCode.INVOICE_IMMUTABLE));
        assertThatThrownBy(() -> stateMachine.assertRecalculatable(InvoiceStatus.FINALIZED))
                .isInstanceOf(InvoicingException.class)
                .satisfies(e -> assertThat(((InvoicingException) e).getErrorCode())
                        .isEqualTo(InvoicingErrorCode.INVOICE_IMMUTABLE));
        assertThatThrownBy(() -> stateMachine.assertFinalizable(InvoiceStatus.VOIDED))
                .isInstanceOf(InvoicingException.class)
                .satisfies(e -> assertThat(((InvoicingException) e).getErrorCode())
                        .isEqualTo(InvoicingErrorCode.INVALID_INVOICE_STATE));

        assertThat(InvoiceNumber.format("inv", 2026, 42L).value()).isEqualTo("INV-2026-000042");

        // Totals invariant mismatch check
        assertThatThrownBy(() -> new InvoiceTotals(
                Money.of("100.00", CurrencyCode.USD),
                Money.zero(CurrencyCode.USD),
                Money.of("15.00", CurrencyCode.USD),
                Money.of("114.99", CurrencyCode.USD)))
                .isInstanceOf(InvoicingException.class)
                .satisfies(e -> assertThat(((InvoicingException) e).getErrorCode())
                        .isEqualTo(InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION));

        assertThatThrownBy(() -> new BillingPeriod(
                Instant.parse("2026-05-01T00:00:00Z"),
                Instant.parse("2026-05-01T00:00:00Z")))
                .isInstanceOf(InvoicingException.class);
    }

    private InvoiceLineDraft line(int num, InvoiceLineType type, String amt, boolean taxable, CurrencyCode ccy) {
        Money m = Money.of(amt, ccy);
        return new InvoiceLineDraft(
                UUID.randomUUID(), num, type, type.name(), null, null, null, null, null, null,
                null, null, null, null, null, null, null, m, taxable, Money.zero(ccy), m, Map.of());
    }
}
