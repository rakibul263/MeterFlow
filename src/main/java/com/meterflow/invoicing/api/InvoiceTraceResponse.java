package com.meterflow.invoicing.api;

import com.meterflow.catalogue.api.PricingCalculationTraceResponse;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Single-call complete invoice explanation tracing lines, pricing calculations,
 * aggregated usage metrics, proration adjustments, and applied tax rules.
 */
public record InvoiceTraceResponse(
        InvoiceResponse invoice,
        List<InvoiceLineResponse> lines,
        List<InvoiceTaxLineResponse> taxLines,
        PricingCalculationTraceResponse pricingCalculationTrace,
        Map<String, Object> summaryTrace
) {
    public InvoiceTraceResponse {
        lines = lines == null ? List.of() : List.copyOf(lines);
        taxLines = taxLines == null ? List.of() : List.copyOf(taxLines);
        summaryTrace = summaryTrace == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(summaryTrace));
    }
}
