package com.meterflow.livespend.domain;

import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.PricingCalculationLineResponse;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.invoicing.api.InvoiceLineType;
import com.meterflow.invoicing.api.TaxEstimateResponse;
import com.meterflow.invoicing.api.TaxableLineInput;
import com.meterflow.livespend.api.MetricSpendBreakdownItem;
import com.meterflow.metering.api.MetricResponse;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import com.meterflow.subscription.api.ProrationAdjustmentResponse;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Pure assembler translating Phase 5 pricing outputs, Phase 6 prorations, Phase 7 tax estimation,
 * and Phase 8 eligible credit balance into live-spend totals using Money DECIMAL128/HALF_EVEN invariants.
 */
@Component
public class SpendCalculationAggregator {

    public PreTaxAssembly assemblePreTaxAndTaxInputs(
            PricingPlanVersionResponse planVersion,
            PricingCalculationTraceResponse pricingTrace,
            List<ProrationAdjustmentResponse> prorations,
            Map<UUID, MetricResponse> metricsById
    ) {
        CurrencyCode currency = planVersion.currency();
        Map<UUID, PricingComponentResponse> componentsById = planVersion.components().stream()
                .collect(Collectors.toMap(PricingComponentResponse::id, Function.identity(), (a, b) -> a));

        Money recurring = Money.zero(currency);
        Money usage = Money.zero(currency);
        Money packages = Money.zero(currency);
        Money commitmentImpact = Money.zero(currency);
        Money prorationTotal = Money.zero(currency);

        List<MetricSpendBreakdownItem> breakdown = new ArrayList<>();
        List<TaxableLineInput> taxInputs = new ArrayList<>();

        for (PricingCalculationLineResponse line : pricingTrace.lines()) {
            PricingComponentResponse component = componentsById.get(line.pricingComponentId());
            boolean proratable = component != null && component.proratable();
            boolean taxable = component == null || component.taxable();

            Money lineAmount = Money.of(line.finalAmount(), currency);
            String type = line.chargeType() == null ? "" : line.chargeType().trim().toUpperCase();

            if (BuiltInChargeTypes.FLAT_FEE.equals(type)) {
                recurring = recurring.add(lineAmount);
            } else if (BuiltInChargeTypes.PER_SEAT.equals(type) && proratable) {
                recurring = recurring.add(lineAmount);
            } else if (BuiltInChargeTypes.PACKAGE.equals(type)) {
                packages = packages.add(lineAmount);
            } else {
                usage = usage.add(lineAmount);
            }

            if (line.commitmentTopUpAmount() != null && line.commitmentTopUpAmount().compareTo(BigDecimal.ZERO) > 0) {
                commitmentImpact = commitmentImpact.add(Money.of(line.commitmentTopUpAmount(), currency));
            }

            InvoiceLineType invoiceLineType = mapLineType(type, proratable);
            taxInputs.add(new TaxableLineInput(invoiceLineType, line.componentName(), taxable, lineAmount.amount()));

            if (line.metricId() != null) {
                MetricResponse metric = metricsById.get(line.metricId());
                breakdown.add(new MetricSpendBreakdownItem(
                        line.metricId(),
                        metric != null ? metric.code() : line.metricCode(),
                        metric != null ? metric.name() : line.componentName(),
                        metric != null ? metric.unit() : "unit",
                        metric != null && metric.aggregationType() != null ? metric.aggregationType().name() : null,
                        type,
                        line.pricingComponentId(),
                        line.componentName(),
                        line.originalQuantity() != null ? line.originalQuantity() : BigDecimal.ZERO,
                        line.consumedAllowanceQuantity() != null ? line.consumedAllowanceQuantity() : BigDecimal.ZERO,
                        line.billableQuantity() != null ? line.billableQuantity() : BigDecimal.ZERO,
                        lineAmount.amount(),
                        currency
                ));
            }
        }

        if (pricingTrace.commitmentTopUpAmount() != null
                && pricingTrace.commitmentTopUpAmount().compareTo(BigDecimal.ZERO) > 0) {
            Money topUp = Money.of(pricingTrace.commitmentTopUpAmount(), currency);
            commitmentImpact = commitmentImpact.add(topUp);
            taxInputs.add(new TaxableLineInput(
                    InvoiceLineType.OTHER_CONFIGURED_CHARGE,
                    "Plan Minimum Commitment Top-Up",
                    true,
                    topUp.amount()
            ));
        }

        if (prorations != null) {
            for (ProrationAdjustmentResponse adj : prorations) {
                if (adj.currency() != currency) {
                    throw new LiveSpendException(
                            LiveSpendErrorCode.CURRENCY_MISMATCH,
                            "Proration currency " + adj.currency() + " mismatches plan currency " + currency
                    );
                }
                Money adjMoney = Money.of(adj.netAdjustmentAmount(), currency);
                prorationTotal = prorationTotal.add(adjMoney);
                taxInputs.add(new TaxableLineInput(
                        InvoiceLineType.PRORATION_ADJUSTMENT,
                        "Mid-Cycle Plan Change Proration Adjustment",
                        true,
                        adjMoney.amount()
                ));
            }
        }

        Money preTaxGross = recurring.add(usage).add(packages)
                .add(Money.of(pricingTrace.commitmentTopUpAmount() != null ? pricingTrace.commitmentTopUpAmount() : BigDecimal.ZERO, currency))
                .add(prorationTotal);

        return new PreTaxAssembly(
                recurring.amount(),
                usage.amount(),
                packages.amount(),
                commitmentImpact.amount(),
                prorationTotal.amount(),
                preTaxGross.amount(),
                breakdown,
                taxInputs
        );
    }

    public FinalEstimateAmounts finalizeAmounts(
            CurrencyCode currency,
            PreTaxAssembly preTax,
            TaxEstimateResponse taxEstimate,
            BigDecimal eligibleCreditBalance
    ) {
        Money subtotalAfterInclusiveAdjustment = Money.of(taxEstimate.preTaxSubtotalAmount(), currency);
        Money tax = Money.of(taxEstimate.estimatedTaxAmount(), currency);
        Money totalBeforeCredits = Money.of(taxEstimate.totalWithTaxAmount(), currency);

        Money creditBal = (eligibleCreditBalance == null || eligibleCreditBalance.compareTo(BigDecimal.ZERO) <= 0)
                ? Money.zero(currency)
                : Money.of(eligibleCreditBalance, currency);

        Money applicableTotal = totalBeforeCredits.amount().compareTo(BigDecimal.ZERO) > 0
                ? totalBeforeCredits
                : Money.zero(currency);

        Money creditOffset = creditBal.compareTo(applicableTotal) >= 0 ? applicableTotal : creditBal;
        Money amountDue = totalBeforeCredits.compareTo(Money.zero(currency)) <= 0
                ? totalBeforeCredits
                : totalBeforeCredits.subtract(creditOffset);

        return new FinalEstimateAmounts(
                subtotalAfterInclusiveAdjustment.amount(),
                tax.amount(),
                totalBeforeCredits.amount(),
                creditBal.amount(),
                creditOffset.amount(),
                amountDue.amount()
        );
    }

    private InvoiceLineType mapLineType(String chargeType, boolean proratable) {
        if (BuiltInChargeTypes.FLAT_FEE.equalsIgnoreCase(chargeType)) {
            return InvoiceLineType.RECURRING_FEE;
        }
        if (BuiltInChargeTypes.PER_SEAT.equalsIgnoreCase(chargeType)) {
            return proratable ? InvoiceLineType.RECURRING_FEE : InvoiceLineType.USAGE_CHARGE;
        }
        if (BuiltInChargeTypes.PER_UNIT.equalsIgnoreCase(chargeType)
                || BuiltInChargeTypes.GRADUATED_TIER.equalsIgnoreCase(chargeType)
                || BuiltInChargeTypes.VOLUME_TIER.equalsIgnoreCase(chargeType)
                || BuiltInChargeTypes.PACKAGE.equalsIgnoreCase(chargeType)) {
            return InvoiceLineType.USAGE_CHARGE;
        }
        return InvoiceLineType.OTHER_CONFIGURED_CHARGE;
    }

    public record PreTaxAssembly(
            BigDecimal recurringCharges,
            BigDecimal usageCharges,
            BigDecimal packageCharges,
            BigDecimal commitmentImpact,
            BigDecimal prorationAmount,
            BigDecimal preTaxGrossAmount,
            List<MetricSpendBreakdownItem> metricBreakdown,
            List<TaxableLineInput> taxableLines
    ) {
    }

    public record FinalEstimateAmounts(
            BigDecimal preTaxSubtotalAmount,
            BigDecimal estimatedTaxAmount,
            BigDecimal totalBeforeCreditsAmount,
            BigDecimal eligibleCreditBalance,
            BigDecimal estimatedCreditOffset,
            BigDecimal estimatedAmountDue
    ) {
    }
}
