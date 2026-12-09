package com.meterflow.invoicing.domain;

import com.meterflow.invoicing.api.InvoiceStatus;
import org.springframework.stereotype.Component;

/**
 * Enforces explicit lifecycle transitions and strict immutability of finalized invoices.
 */
@Component
public class InvoiceStateMachine {

    public void assertRecalculatable(InvoiceStatus currentStatus) {
        if (currentStatus == InvoiceStatus.FINALIZED) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_IMMUTABLE,
                    "Finalized invoices are immutable and cannot be recalculated."
            );
        }
        if (currentStatus != InvoiceStatus.DRAFT) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVALID_INVOICE_STATE,
                    "Only DRAFT invoices can be recalculated (current: " + currentStatus + ")."
            );
        }
    }

    public InvoiceStatus assertFinalizable(InvoiceStatus currentStatus) {
        if (currentStatus == InvoiceStatus.FINALIZED) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_IMMUTABLE,
                    "Invoice is already finalized and immutable."
            );
        }
        if (currentStatus != InvoiceStatus.DRAFT) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVALID_INVOICE_STATE,
                    "Cannot finalize invoice in state " + currentStatus + "."
            );
        }
        return InvoiceStatus.FINALIZED;
    }

    public InvoiceStatus assertVoidable(InvoiceStatus currentStatus) {
        if (currentStatus == InvoiceStatus.FINALIZED) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_IMMUTABLE,
                    "Finalized invoices cannot be voided directly; issue a credit note in Phase 8."
            );
        }
        if (currentStatus != InvoiceStatus.DRAFT) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVALID_INVOICE_STATE,
                    "Cannot void invoice in state " + currentStatus + "."
            );
        }
        return InvoiceStatus.VOIDED;
    }
}
