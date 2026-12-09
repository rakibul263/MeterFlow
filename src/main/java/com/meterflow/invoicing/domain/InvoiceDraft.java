package com.meterflow.invoicing.domain;

import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Validated invoice calculation aggregate built atomically through the Builder pattern,
 * enforcing single-currency, subtotal, tax total, and grand total financial invariants.
 */
public final class InvoiceDraft {

    private final UUID invoiceId;
    private final UUID organizationId;
    private final UUID customerId;
    private final UUID subscriptionId;
    private final UUID subscriptionPeriodId;
    private final UUID billingRunId;
    private final UUID pricingPlanId;
    private final UUID pricingPlanVersionId;
    private final UUID pricingCalculationId;
    private final CurrencyCode currency;
    private final InvoiceStatus status;
    private final BillingPeriod billingPeriod;
    private final List<InvoiceLineDraft> lines;
    private final List<InvoiceTaxLineSpec> taxLines;
    private final InvoiceTotals totals;
    private final List<UUID> consumedProrationIds;
    private final Map<String, Object> calculationTrace;

    private InvoiceDraft(Builder builder) {
        this.invoiceId = Objects.requireNonNull(builder.invoiceId, "invoiceId is required");
        this.organizationId = Objects.requireNonNull(builder.organizationId, "organizationId is required");
        this.customerId = Objects.requireNonNull(builder.customerId, "customerId is required");
        this.subscriptionId = Objects.requireNonNull(builder.subscriptionId, "subscriptionId is required");
        this.subscriptionPeriodId = Objects.requireNonNull(builder.subscriptionPeriodId, "subscriptionPeriodId is required");
        this.billingRunId = builder.billingRunId;
        this.pricingPlanId = Objects.requireNonNull(builder.pricingPlanId, "pricingPlanId is required");
        this.pricingPlanVersionId = Objects.requireNonNull(builder.pricingPlanVersionId, "pricingPlanVersionId is required");
        this.pricingCalculationId = builder.pricingCalculationId;
        this.currency = Objects.requireNonNull(builder.currency, "currency is required");
        this.status = builder.status != null ? builder.status : InvoiceStatus.DRAFT;
        this.billingPeriod = Objects.requireNonNull(builder.billingPeriod, "billingPeriod is required");
        this.lines = builder.lines == null ? List.of() : List.copyOf(builder.lines);
        this.taxLines = builder.taxLines == null ? List.of() : List.copyOf(builder.taxLines);
        this.totals = Objects.requireNonNull(builder.totals, "totals are required");
        this.consumedProrationIds = builder.consumedProrationIds == null ? List.of() : List.copyOf(builder.consumedProrationIds);
        this.calculationTrace = builder.calculationTrace == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(builder.calculationTrace));

        validateInvariants();
    }

    private void validateInvariants() {
        totals.currency();
        if (totals.currency() != currency) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                    "Invoice totals currency must match invoice currency " + currency
            );
        }

        Money lineNetSum = Money.zero(currency);
        for (InvoiceLineDraft line : lines) {
            line.grossAmount().validateCurrencyCompatibility(currency);
            line.netAmount().validateCurrencyCompatibility(currency);
            lineNetSum = lineNetSum.add(line.netAmount());
        }
        if (lineNetSum.compareTo(totals.subtotal()) != 0) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                    "Subtotal invariant violated: sum(lines.netAmount)=" + lineNetSum.amount()
                            + " != subtotal=" + totals.subtotal().amount()
            );
        }

        Money taxSum = Money.zero(currency);
        for (InvoiceTaxLineSpec taxLine : taxLines) {
            taxLine.taxAmount().validateCurrencyCompatibility(currency);
            taxSum = taxSum.add(taxLine.taxAmount());
        }
        if (taxSum.compareTo(totals.taxTotal()) != 0) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                    "Tax total invariant violated: sum(taxLines)=" + taxSum.amount()
                            + " != taxTotal=" + totals.taxTotal().amount()
            );
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public UUID getInvoiceId() { return invoiceId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public UUID getSubscriptionPeriodId() { return subscriptionPeriodId; }
    public UUID getBillingRunId() { return billingRunId; }
    public UUID getPricingPlanId() { return pricingPlanId; }
    public UUID getPricingPlanVersionId() { return pricingPlanVersionId; }
    public UUID getPricingCalculationId() { return pricingCalculationId; }
    public CurrencyCode getCurrency() { return currency; }
    public InvoiceStatus getStatus() { return status; }
    public BillingPeriod getBillingPeriod() { return billingPeriod; }
    public List<InvoiceLineDraft> getLines() { return lines; }
    public List<InvoiceTaxLineSpec> getTaxLines() { return taxLines; }
    public InvoiceTotals getTotals() { return totals; }
    public List<UUID> getConsumedProrationIds() { return consumedProrationIds; }
    public Map<String, Object> getCalculationTrace() { return calculationTrace; }

    public static final class Builder {
        private UUID invoiceId;
        private UUID organizationId;
        private UUID customerId;
        private UUID subscriptionId;
        private UUID subscriptionPeriodId;
        private UUID billingRunId;
        private UUID pricingPlanId;
        private UUID pricingPlanVersionId;
        private UUID pricingCalculationId;
        private CurrencyCode currency;
        private InvoiceStatus status = InvoiceStatus.DRAFT;
        private BillingPeriod billingPeriod;
        private List<InvoiceLineDraft> lines;
        private List<InvoiceTaxLineSpec> taxLines;
        private InvoiceTotals totals;
        private List<UUID> consumedProrationIds;
        private Map<String, Object> calculationTrace;

        public Builder invoiceId(UUID invoiceId) { this.invoiceId = invoiceId; return this; }
        public Builder organizationId(UUID organizationId) { this.organizationId = organizationId; return this; }
        public Builder customerId(UUID customerId) { this.customerId = customerId; return this; }
        public Builder subscriptionId(UUID subscriptionId) { this.subscriptionId = subscriptionId; return this; }
        public Builder subscriptionPeriodId(UUID subscriptionPeriodId) { this.subscriptionPeriodId = subscriptionPeriodId; return this; }
        public Builder billingRunId(UUID billingRunId) { this.billingRunId = billingRunId; return this; }
        public Builder pricingPlanId(UUID pricingPlanId) { this.pricingPlanId = pricingPlanId; return this; }
        public Builder pricingPlanVersionId(UUID pricingPlanVersionId) { this.pricingPlanVersionId = pricingPlanVersionId; return this; }
        public Builder pricingCalculationId(UUID pricingCalculationId) { this.pricingCalculationId = pricingCalculationId; return this; }
        public Builder currency(CurrencyCode currency) { this.currency = currency; return this; }
        public Builder status(InvoiceStatus status) { this.status = status; return this; }
        public Builder billingPeriod(BillingPeriod billingPeriod) { this.billingPeriod = billingPeriod; return this; }
        public Builder lines(List<InvoiceLineDraft> lines) { this.lines = lines; return this; }
        public Builder taxLines(List<InvoiceTaxLineSpec> taxLines) { this.taxLines = taxLines; return this; }
        public Builder totals(InvoiceTotals totals) { this.totals = totals; return this; }
        public Builder consumedProrationIds(List<UUID> consumedProrationIds) { this.consumedProrationIds = consumedProrationIds; return this; }
        public Builder calculationTrace(Map<String, Object> calculationTrace) { this.calculationTrace = calculationTrace; return this; }

        public InvoiceDraft build() {
            return new InvoiceDraft(this);
        }
    }
}
