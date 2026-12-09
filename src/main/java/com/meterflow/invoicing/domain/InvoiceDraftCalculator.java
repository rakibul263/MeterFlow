package com.meterflow.invoicing.domain;

import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.PricingCalculationLineResponse;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.invoicing.api.InvoiceLineType;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import com.meterflow.subscription.api.BillableSubscriptionPeriod;
import com.meterflow.subscription.api.ProrationAdjustmentResponse;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Pure domain assembler converting Phase 5 pricing calculation outcomes, Phase 6 proration adjustments,
 * and configurable Phase 7 tax rules into a validated {@link InvoiceDraft}.
 */
@Component
public class InvoiceDraftCalculator {

    private final TaxCalculator taxCalculator;
    private final InvoiceTraceVisitor traceVisitor;

    public InvoiceDraftCalculator(TaxCalculator taxCalculator, InvoiceTraceVisitor traceVisitor) {
        this.taxCalculator = taxCalculator;
        this.traceVisitor = traceVisitor;
    }

    public InvoiceDraft calculateDraft(
            UUID invoiceId,
            UUID billingRunId,
            BillableSubscriptionPeriod period,
            PricingPlanVersionResponse planVersion,
            PricingCalculationTraceResponse pricingTrace,
            List<ProrationAdjustmentResponse> unconsumedProrations,
            List<TaxRuleSpec> orgTaxRules,
            Instant calculatedAt
    ) {
        Objects.requireNonNull(invoiceId, "invoiceId is required");
        Objects.requireNonNull(period, "period is required");
        Objects.requireNonNull(planVersion, "planVersion is required");
        Objects.requireNonNull(pricingTrace, "pricingTrace is required");
        Objects.requireNonNull(calculatedAt, "calculatedAt is required");

        CurrencyCode currency = period.currency();
        if (planVersion.currency() != currency) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                    "Plan version currency " + planVersion.currency() + " mismatches subscription currency " + currency
            );
        }
        if (pricingTrace.currency() != currency) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                    "Pricing calculation currency " + pricingTrace.currency() + " mismatches subscription currency " + currency
            );
        }

        Map<UUID, PricingComponentResponse> componentsById = planVersion.components().stream()
                .collect(Collectors.toMap(PricingComponentResponse::id, Function.identity(), (a, b) -> a));

        BillingPeriod billingPeriod = new BillingPeriod(period.periodStart(), period.effectivePeriodEnd());
        List<InvoiceLineDraft> rawLines = new ArrayList<>();
        int lineNumber = 1;

        for (PricingCalculationLineResponse calcLine : pricingTrace.lines()) {
            PricingComponentResponse component = componentsById.get(calcLine.pricingComponentId());
            boolean proratable = component != null && component.proratable();
            boolean taxable = component == null || component.taxable();

            InvoiceLineType lineType = mapLineType(calcLine.chargeType(), proratable);
            Money amount = Money.of(calcLine.finalAmount(), currency);

            Map<String, Object> metadata = new LinkedHashMap<>(calcLine.tracePayload());
            metadata.put("chargeType", calcLine.chargeType());
            if (calcLine.tierAllocations() != null && !calcLine.tierAllocations().isEmpty()) {
                metadata.put("tierAllocations", calcLine.tierAllocations());
            }
            if (calcLine.packageSize() != null) {
                metadata.put("packageSize", calcLine.packageSize());
                metadata.put("packagesCharged", calcLine.packagesCharged());
                if (calcLine.packageRoundingPolicy() != null) {
                    metadata.put("packageRoundingPolicy", calcLine.packageRoundingPolicy().name());
                }
            }
            if (calcLine.minimumCommitmentAmount() != null) {
                metadata.put("minimumCommitmentAmount", calcLine.minimumCommitmentAmount());
                metadata.put("commitmentTopUpAmount", calcLine.commitmentTopUpAmount());
            }

            rawLines.add(new InvoiceLineDraft(
                    UUID.randomUUID(),
                    lineNumber++,
                    lineType,
                    calcLine.componentName(),
                    calcLine.metricId(),
                    calcLine.metricCode(),
                    calcLine.pricingComponentId(),
                    planVersion.id(),
                    pricingTrace.calculationId(),
                    calcLine.id(),
                    calcLine.aggregationId(),
                    calcLine.aggregationRevision(),
                    null,
                    calcLine.originalQuantity(),
                    calcLine.consumedAllowanceQuantity(),
                    calcLine.billableQuantity(),
                    calcLine.unitPrice(),
                    amount,
                    taxable,
                    Money.zero(currency),
                    amount,
                    Collections.unmodifiableMap(metadata)
            ));
        }

        if (pricingTrace.commitmentTopUpAmount() != null
                && pricingTrace.commitmentTopUpAmount().compareTo(BigDecimal.ZERO) > 0) {
            Money topUp = Money.ofNonNegative(pricingTrace.commitmentTopUpAmount(), currency);
            Map<String, Object> commitMeta = new LinkedHashMap<>();
            commitMeta.put("minimumCommitmentAmount", pricingTrace.minimumCommitmentAmount());
            commitMeta.put("subtotalBeforeCommitment", pricingTrace.subtotalBeforeCommitment());
            commitMeta.put("commitmentTopUpAmount", pricingTrace.commitmentTopUpAmount());

            rawLines.add(new InvoiceLineDraft(
                    UUID.randomUUID(),
                    lineNumber++,
                    InvoiceLineType.OTHER_CONFIGURED_CHARGE,
                    "Plan Minimum Commitment Top-Up",
                    null,
                    null,
                    null,
                    planVersion.id(),
                    pricingTrace.calculationId(),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    topUp,
                    true,
                    Money.zero(currency),
                    topUp,
                    Collections.unmodifiableMap(commitMeta)
            ));
        }

        List<UUID> consumedProrationIds = new ArrayList<>();
        if (unconsumedProrations != null) {
            for (ProrationAdjustmentResponse adj : unconsumedProrations) {
                if (adj.currency() != currency) {
                    throw new InvoicingException(
                            InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                            "Proration adjustment currency " + adj.currency() + " mismatches invoice currency " + currency
                    );
                }
                Money adjMoney = Money.of(adj.netAdjustmentAmount(), currency);
                Map<String, Object> adjMeta = new LinkedHashMap<>();
                adjMeta.put("oldPlanVersionId", adj.oldPlanVersionId().toString());
                adjMeta.put("newPlanVersionId", adj.newPlanVersionId().toString());
                adjMeta.put("effectiveAt", adj.effectiveAt().toString());
                adjMeta.put("prorationFraction", adj.prorationFraction());
                adjMeta.put("unusedOldValue", adj.unusedOldValue());
                adjMeta.put("remainingNewValue", adj.remainingNewValue());

                rawLines.add(new InvoiceLineDraft(
                        UUID.randomUUID(),
                        lineNumber++,
                        InvoiceLineType.PRORATION_ADJUSTMENT,
                        "Mid-Cycle Plan Change Proration Adjustment",
                        null,
                        null,
                        null,
                        adj.newPlanVersionId(),
                        null,
                        null,
                        null,
                        null,
                        adj.id(),
                        null,
                        null,
                        null,
                        null,
                        adjMoney,
                        true,
                        Money.zero(currency),
                        adjMoney,
                        Collections.unmodifiableMap(adjMeta)
                ));
                consumedProrationIds.add(adj.id());
            }
        }

        Instant taxEffectiveTimestamp = period.effectivePeriodEnd();
        TaxCalculationResult taxResult = taxCalculator.calculate(
                rawLines, orgTaxRules, taxEffectiveTimestamp, currency);

        Money lineGrossSum = Money.zero(currency);
        for (InvoiceLineDraft line : rawLines) {
            lineGrossSum = lineGrossSum.add(line.grossAmount());
        }

        List<InvoiceLineDraft> finalizedLines = applyInclusiveAdjustmentIfNeeded(
                rawLines, taxResult, currency);

        Money subtotal = Money.zero(currency);
        for (InvoiceLineDraft line : finalizedLines) {
            subtotal = subtotal.add(line.netAmount());
        }
        Money discount = Money.zero(currency);
        Money taxTotal = taxResult.totalTaxAmount();
        Money grandTotal = subtotal.subtract(discount).add(taxTotal);

        InvoiceTotals totals = new InvoiceTotals(subtotal, discount, taxTotal, grandTotal);
        Map<String, Object> trace = traceVisitor.visit(
                billingPeriod, pricingTrace, finalizedLines, taxResult, totals, calculatedAt);

        return InvoiceDraft.builder()
                .invoiceId(invoiceId)
                .organizationId(period.organizationId())
                .customerId(period.customerId())
                .subscriptionId(period.subscriptionId())
                .subscriptionPeriodId(period.subscriptionPeriodId())
                .billingRunId(billingRunId)
                .pricingPlanId(period.pricingPlanId())
                .pricingPlanVersionId(planVersion.id())
                .pricingCalculationId(pricingTrace.calculationId())
                .currency(currency)
                .status(InvoiceStatus.DRAFT)
                .billingPeriod(billingPeriod)
                .lines(finalizedLines)
                .taxLines(taxResult.taxLines())
                .totals(totals)
                .consumedProrationIds(consumedProrationIds)
                .calculationTrace(trace)
                .build();
    }

    private List<InvoiceLineDraft> applyInclusiveAdjustmentIfNeeded(
            List<InvoiceLineDraft> rawLines,
            TaxCalculationResult taxResult,
            CurrencyCode currency
    ) {
        if (taxResult.totalInclusiveExtractedTax().isZero()) {
            return rawLines;
        }
        // In INCLUSIVE mode, subtract extracted invoice tax once from the last taxable line with >= tax
        // or allocate against subtotal cleanly so sum(lines.netAmount) + taxTotal == original inclusive gross.
        Money remainingToExtract = taxResult.totalInclusiveExtractedTax();
        List<InvoiceLineDraft> adjusted = new ArrayList<>(rawLines.size());
        for (InvoiceLineDraft line : rawLines) {
            if (!remainingToExtract.isZero() && line.taxable() && line.grossAmount().amount().compareTo(BigDecimal.ZERO) > 0) {
                Money deduction = line.grossAmount().compareTo(remainingToExtract) >= 0
                        ? remainingToExtract
                        : line.grossAmount();
                Money newNet = line.grossAmount().subtract(deduction);
                adjusted.add(new InvoiceLineDraft(
                        line.id(), line.lineNumber(), line.lineType(), line.description(),
                        line.metricId(), line.metricCode(), line.pricingComponentId(),
                        line.pricingPlanVersionId(), line.pricingCalculationId(), line.pricingCalculationLineId(),
                        line.usageAggregationId(), line.usageAggregationRevision(), line.prorationAdjustmentId(),
                        line.quantity(), line.freeAllowanceDeducted(), line.billableQuantity(), line.unitPrice(),
                        line.grossAmount(), line.taxable(), deduction, newNet, line.calculationMetadata()
                ));
                remainingToExtract = remainingToExtract.subtract(deduction);
            } else {
                adjusted.add(line);
            }
        }
        if (!remainingToExtract.isZero()) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                    "Unable to reconcile inclusive tax extraction across invoice lines."
            );
        }
        return adjusted;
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
}
