package com.meterflow.invoicing.api;

/**
 * Audit event categories recorded on {@code invoice_history}.
 */
public enum InvoiceHistoryEventType {
    DRAFT_CREATED,
    DRAFT_RECALCULATED,
    FINALIZED,
    VOIDED,
    OPERATION_FAILED
}
