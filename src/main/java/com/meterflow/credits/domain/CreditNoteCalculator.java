package com.meterflow.credits.domain;

import com.meterflow.invoicing.api.InvoiceLineResponse;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.api.InvoiceTaxLineResponse;
import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Calculates validated credit note line subtotals, proportional historical tax adjustments
 * (preserving original invoice tax snapshots without double-taxing), and remaining correctable limits.
 */
@Component
public class CreditNoteCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public ComputedCreditNote compute(
            InvoiceResponse invoice,
            List<InvoiceLineResponse> invoiceLines,
            List<InvoiceTaxLineResponse> invoiceTaxLines,
            Money alreadyCreditedSubtotal,
            Money alreadyCreditedTax,
            Money alreadyCreditedTotal,
            List<RequestedLine> requestedLines
    ) {
        Objects.requireNonNull(invoice, "invoice is required");
        if (invoice.status() != InvoiceStatus.FINALIZED) {
            throw new CreditsException(
                    CreditsErrorCode.INVOICE_NOT_ELIGIBLE_FOR_CREDIT,
                    "Credit notes can only be issued against FINALIZED invoices (status=" + invoice.status() + ")."
            );
        }
        if (requestedLines == null || requestedLines.isEmpty()) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_CREDIT_NOTE_LINES,
                    "At least one credit note line is required."
            );
        }

        CurrencyCode currency = invoice.currency();
        Map<UUID, InvoiceLineResponse> linesById = invoiceLines == null ? Map.of() :
                invoiceLines.stream().collect(Collectors.toMap(InvoiceLineResponse::id, Function.identity(), (a, b) -> a));
        List<InvoiceTaxLineResponse> taxSnapshots = invoiceTaxLines == null ? List.of() : invoiceTaxLines;

        Money invoiceSubtotal = Money.of(invoice.subtotalAmount(), currency);
        Money invoiceTaxTotal = Money.of(invoice.taxTotalAmount(), currency);
        Money invoiceGrandTotal = Money.of(invoice.grandTotalAmount(), currency);

        Money remCorrectableSubtotal = invoiceSubtotal.subtract(alreadyCreditedSubtotal);
        Money remCorrectableTax = invoiceTaxTotal.subtract(alreadyCreditedTax);
        Money remCorrectableTotal = invoiceGrandTotal.subtract(alreadyCreditedTotal);

        List<ComputedLine> computedLines = new ArrayList<>(requestedLines.size());
        Money totalSubtotal = Money.zero(currency);
        Money totalTax = Money.zero(currency);
        Money totalAmount = Money.zero(currency);

        int lineNumber = 1;
        for (RequestedLine req : requestedLines) {
            Money lineSubtotal = Money.of(req.subtotalAmount(), currency);
            if (lineSubtotal.isNegative() || lineSubtotal.isZero()) {
                throw new CreditsException(
                        CreditsErrorCode.INVALID_CREDIT_NOTE_LINES,
                        "Credit note line subtotal must be strictly positive."
                );
            }

            InvoiceLineResponse originalLine = null;
            if (req.originalInvoiceLineId() != null) {
                originalLine = linesById.get(req.originalInvoiceLineId());
                if (originalLine == null) {
                    throw new CreditsException(
                            CreditsErrorCode.INVALID_CREDIT_NOTE_LINES,
                            "Referenced invoice line " + req.originalInvoiceLineId() + " does not belong to invoice " + invoice.id()
                    );
                }
                if (lineSubtotal.amount().compareTo(originalLine.netAmount().max(BigDecimal.ZERO)) > 0
                        && originalLine.netAmount().compareTo(BigDecimal.ZERO) >= 0) {
                    throw new CreditsException(
                            CreditsErrorCode.EXCEEDS_CORRECTABLE_AMOUNT,
                            "Line subtotal " + lineSubtotal + " exceeds original invoice line net amount " + originalLine.netAmount()
                    );
                }
            }

            Money lineTax;
            UUID appliedTaxRuleId = null;
            BigDecimal appliedRate = null;
            Map<String, Object> metadata = new LinkedHashMap<>();

            boolean lineTaxable = req.includeHistoricalTax()
                    && (originalLine == null || originalLine.taxable());

            if (req.explicitTaxAmount() != null) {
                lineTax = Money.of(req.explicitTaxAmount(), currency);
                if (lineTax.isNegative()) {
                    throw new CreditsException(
                            CreditsErrorCode.INVALID_CREDIT_NOTE_LINES,
                            "Explicit credit note line tax amount must not be negative."
                    );
                }
                metadata.put("taxSource", "EXPLICIT");
            } else if (lineTaxable && !taxSnapshots.isEmpty()) {
                BigDecimal rawTaxSum = BigDecimal.ZERO;
                for (InvoiceTaxLineResponse snap : taxSnapshots) {
                    boolean applies = originalLine == null
                            || snap.applicableCategory().matches(originalLine.lineType());
                    if (applies && snap.taxAmount().compareTo(BigDecimal.ZERO) > 0) {
                        BigDecimal deltaTax;
                        if (snap.calculationMode() == TaxCalculationMode.INCLUSIVE) {
                            BigDecimal div = HUNDRED.add(snap.ratePercent(), Money.INTERMEDIATE_CONTEXT);
                            deltaTax = lineSubtotal.amount()
                                    .multiply(snap.ratePercent(), Money.INTERMEDIATE_CONTEXT)
                                    .divide(div, Money.INTERMEDIATE_CONTEXT);
                        } else {
                            deltaTax = lineSubtotal.amount()
                                    .multiply(snap.ratePercent(), Money.INTERMEDIATE_CONTEXT)
                                    .divide(HUNDRED, Money.INTERMEDIATE_CONTEXT);
                        }
                        rawTaxSum = rawTaxSum.add(deltaTax, Money.INTERMEDIATE_CONTEXT);
                        if (appliedTaxRuleId == null) {
                            appliedTaxRuleId = snap.taxRuleId();
                            appliedRate = snap.ratePercent();
                        }
                    }
                }
                lineTax = Money.ofNonNegative(rawTaxSum, currency);
                metadata.put("taxSource", "HISTORICAL_SNAPSHOT");
                if (appliedRate != null) {
                    metadata.put("taxRatePercentSnapshot", appliedRate);
                }
            } else {
                lineTax = Money.zero(currency);
                metadata.put("taxSource", "NONE");
            }

            Money lineTotal = lineSubtotal.add(lineTax);
            metadata.put("originalSubtotalBilled", originalLine != null ? originalLine.netAmount() : null);

            computedLines.add(new ComputedLine(
                    lineNumber++,
                    req.originalInvoiceLineId(),
                    req.description().trim(),
                    req.quantity(),
                    lineSubtotal,
                    lineTax,
                    lineTotal,
                    appliedTaxRuleId,
                    appliedRate,
                    metadata
            ));

            totalSubtotal = totalSubtotal.add(lineSubtotal);
            totalTax = totalTax.add(lineTax);
            totalAmount = totalAmount.add(lineTotal);
        }

        if (totalSubtotal.compareTo(remCorrectableSubtotal) > 0
                || totalTax.compareTo(remCorrectableTax) > 0
                || totalAmount.compareTo(remCorrectableTotal) > 0) {
            throw new CreditsException(
                    CreditsErrorCode.EXCEEDS_CORRECTABLE_AMOUNT,
                    "Credit note totals (" + totalSubtotal + " + " + totalTax + " tax = " + totalAmount
                            + ") exceed remaining correctable limits (" + remCorrectableSubtotal
                            + " + " + remCorrectableTax + " tax = " + remCorrectableTotal + ")."
            );
        }

        return new ComputedCreditNote(currency, totalSubtotal, totalTax, totalAmount, List.copyOf(computedLines));
    }

    public record RequestedLine(
            UUID originalInvoiceLineId,
            String description,
            BigDecimal quantity,
            BigDecimal subtotalAmount,
            BigDecimal explicitTaxAmount,
            boolean includeHistoricalTax
    ) {
    }

    public record ComputedLine(
            int lineNumber,
            UUID originalInvoiceLineId,
            String description,
            BigDecimal quantity,
            Money subtotalAmount,
            Money taxAmount,
            Money totalAmount,
            UUID taxRuleId,
            BigDecimal taxRateSnapshot,
            Map<String, Object> metadata
    ) {
    }

    public record ComputedCreditNote(
            CurrencyCode currency,
            Money subtotalAmount,
            Money taxAmount,
            Money totalAmount,
            List<ComputedLine> lines
    ) {
    }
}
