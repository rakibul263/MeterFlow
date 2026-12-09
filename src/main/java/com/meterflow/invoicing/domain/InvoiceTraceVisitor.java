package com.meterflow.invoicing.domain;

import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Visitor assembling an auditable, single-call invoice calculation trace linking
 * billing period, Phase 5 pricing calculation, Phase 4 aggregation provenance,
 * Phase 6 proration adjustments, and applied tax rules.
 */
@Component
public class InvoiceTraceVisitor {

    public Map<String, Object> visit(
            BillingPeriod period,
            PricingCalculationTraceResponse pricingTrace,
            List<InvoiceLineDraft> lines,
            TaxCalculationResult taxResult,
            InvoiceTotals totals,
            Instant calculatedAt
    ) {
        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("billingPeriodStart", period.startInclusive().toString());
        trace.put("billingPeriodEnd", period.endExclusive().toString());
        trace.put("currency", totals.currency().name());
        trace.put("roundingMode", Money.ROUNDING_MODE.name());
        trace.put("calculatedAt", calculatedAt.toString());

        if (pricingTrace != null) {
            trace.put("pricingCalculationId", pricingTrace.calculationId().toString());
            trace.put("pricingPlanId", pricingTrace.pricingPlanId().toString());
            trace.put("pricingPlanVersionId", pricingTrace.pricingPlanVersionId().toString());
            trace.put("planCode", pricingTrace.planCode());
            trace.put("planVersionNumber", pricingTrace.versionNumber());
            trace.put("pricingFinalTotal", pricingTrace.finalTotalAmount());
        }

        List<Map<String, Object>> lineTraces = new ArrayList<>(lines.size());
        for (InvoiceLineDraft line : lines) {
            Map<String, Object> lt = new LinkedHashMap<>();
            lt.put("lineNumber", line.lineNumber());
            lt.put("lineType", line.lineType().name());
            lt.put("description", line.description());
            lt.put("grossAmount", line.grossAmount().amount());
            lt.put("netAmount", line.netAmount().amount());
            lt.put("taxable", line.taxable());
            if (line.metricId() != null) {
                lt.put("metricId", line.metricId().toString());
            }
            if (line.usageAggregationId() != null) {
                lt.put("usageAggregationId", line.usageAggregationId().toString());
                lt.put("usageAggregationRevision", line.usageAggregationRevision());
            }
            if (line.prorationAdjustmentId() != null) {
                lt.put("prorationAdjustmentId", line.prorationAdjustmentId().toString());
            }
            lineTraces.add(Collections.unmodifiableMap(lt));
        }
        trace.put("lines", List.copyOf(lineTraces));

        List<Map<String, Object>> taxTraces = new ArrayList<>(taxResult.taxLines().size());
        for (InvoiceTaxLineSpec tl : taxResult.taxLines()) {
            Map<String, Object> tt = new LinkedHashMap<>();
            tt.put("taxRuleId", tl.taxRuleId().toString());
            tt.put("taxRuleCode", tl.taxRuleCodeSnapshot());
            tt.put("taxName", tl.taxNameSnapshot());
            tt.put("ratePercent", tl.ratePercentSnapshot());
            tt.put("mode", tl.calculationModeSnapshot().name());
            tt.put("taxableBasis", tl.taxableBasisAmount().amount());
            tt.put("taxAmount", tl.taxAmount().amount());
            taxTraces.add(Collections.unmodifiableMap(tt));
        }
        trace.put("taxLines", List.copyOf(taxTraces));
        trace.put("subtotalAmount", totals.subtotal().amount());
        trace.put("taxTotalAmount", totals.taxTotal().amount());
        trace.put("grandTotalAmount", totals.grandTotal().amount());

        return Collections.unmodifiableMap(trace);
    }
}
